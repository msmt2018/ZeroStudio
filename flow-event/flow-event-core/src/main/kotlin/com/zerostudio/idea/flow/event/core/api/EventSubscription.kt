package com.zerostudio.idea.flow.event.core.api

import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionRegistry
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.dispatch.EventDispatchResult
import com.zerostudio.idea.flow.event.core.error.EventDeliveryException
import com.zerostudio.idea.flow.event.core.error.SubscriberFailure
import com.zerostudio.idea.flow.event.core.error.SubscriberFailureAction
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Starts a managed subscriber in [coroutineScope]. A private SupervisorJob isolates subscriber
 * failure from siblings while retaining cancellation from the caller's parent scope.
 *
 * The returned handle owns only this subscription. Closing it cancels collection and unregisters
 * the job; joining it waits for the collection coroutine to finish.
 */
public fun <T : Event> EventSubscriber.subscribe(
  topic: EventTopic<T>,
  scopeId: ScopeId,
  coroutineScope: CoroutineScope,
  registry: SubscriptionRegistry,
  options: SubscriptionOptions = SubscriptionOptions(topic.id),
  handler: suspend (EventEnvelope<T>) -> Unit,
): SubscriptionHandle {
  val supervisor = SupervisorJob(coroutineScope.coroutineContext[Job])
  val subscriptionScope = CoroutineScope(coroutineScope.coroutineContext + supervisor)
  val job = subscriptionScope.launch(start = CoroutineStart.LAZY) {
    events(topic, scopeId).collect { envelope ->
      dispatchSubscriptionEvent(envelope, options, handler)
    }
  }

  // Complete the private supervisor after its sole child finishes. This avoids creating
  // a close-watcher coroutine and preserves structured cancellation from the parent.
  job.invokeOnCompletion { supervisor.complete() }
  val handle = registry.register(job)
  job.start()
  return handle
}

private suspend fun <T : Event> dispatchSubscriptionEvent(
  envelope: EventEnvelope<T>,
  options: SubscriptionOptions,
  handler: suspend (EventEnvelope<T>) -> Unit,
) {
  val result = try {
    options.dispatcher.dispatch { handler(envelope) }
  } catch (cancelled: CancellationException) {
    throw cancelled
  } catch (fatal: Error) {
    throw fatal
  } catch (failure: Throwable) {
    EventDispatchResult.Failed(failure)
  }

  when (result) {
    EventDispatchResult.Completed -> Unit
    is EventDispatchResult.Failed -> {
      if (result.cause is CancellationException || result.cause is Error) throw result.cause
      handleSubscriberFailure(options, envelope, result.cause)
    }
  }
}

private suspend fun <T : Event> handleSubscriberFailure(
  options: SubscriptionOptions,
  envelope: EventEnvelope<T>,
  cause: Throwable,
) {
  val failure = SubscriberFailure(options.name, envelope, cause)
  when (options.errorHandler.onFailure(failure)) {
    SubscriberFailureAction.CONTINUE -> Unit
    SubscriberFailureAction.CANCEL_SUBSCRIPTION ->
      throw CancellationException("Subscription '${options.name}' cancelled after handler failure")
        .also { it.initCause(cause) }
    SubscriberFailureAction.PROPAGATE ->
      throw EventDeliveryException(options.name, cause)
  }
}
