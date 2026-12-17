# Contracts ConnectivityChanged invariant audit — PR #644

`ConnectivityChanged` contains a bounded optional platform network label and an immutable set of all applicable transport types.

The KDoc rule states that `networkType` is populated only for a single transport. The Android producer in `ConnectivityEventBridge.toEvent()` already uses `eventTransports.singleOrNull()?.name`. The Contracts constructor now enforces the same rule:

- null networkType is valid for zero, one or multiple transports;
- non-null networkType requires exactly one transport;
- multiple simultaneous transports remain represented by the authoritative immutable `transports` set.

This is a focused field invariant, not a complete Network state-machine acceptance. HTTP, transfer and WebSocket lifecycle producer/consumer integration remains separate. No test source or test plan was added.
