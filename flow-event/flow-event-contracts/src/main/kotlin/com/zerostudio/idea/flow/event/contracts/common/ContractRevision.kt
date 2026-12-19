package com.zerostudio.idea.flow.event.contracts.common

import com.zerostudio.idea.flow.event.core.model.EventVersion

/** Business aggregate revision; distinct from delivery sequence and topic schema version. */
public typealias ContractRevision = EventVersion
