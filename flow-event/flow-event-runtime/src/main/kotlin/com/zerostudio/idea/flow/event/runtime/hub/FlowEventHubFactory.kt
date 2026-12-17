package com.zerostudio.idea.flow.event.runtime.hub

/** Constructs hubs from explicit dependencies; this factory owns no global state. */
public object FlowEventHubFactory {
  public fun create(config: EventHubConfig): FlowEventHub =
    FlowEventHub(
      bus = config.bus,
      parentScope = config.parentScope,
      shutdownBus = config.shutdownBus,
      releaseScope = config.releaseScope,
      observer = config.observer,
    )
}
