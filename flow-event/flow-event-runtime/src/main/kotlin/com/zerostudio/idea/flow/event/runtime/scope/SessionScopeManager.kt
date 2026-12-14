package com.zerostudio.idea.flow.event.runtime.scope

import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain

/** Owns generic remote or application session scopes beneath their lifecycle owner. */
public class SessionScopeManager(parent: EventDomain) :
  ScopeLifecycleManager(parent, EventScopeType.SESSION)
