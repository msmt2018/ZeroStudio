package com.zerostudio.idea.flow.event.runtime.scope

import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain

/** Owns account-isolated scopes beneath the application domain. */
public class AccountScopeManager(parent: EventDomain) :
  ScopeLifecycleManager(parent, EventScopeType.ACCOUNT)
