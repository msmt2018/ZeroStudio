# AI Chat Storage Android

Room-backed implementation of the provider-neutral ChatRepository. Conversation, message and attachment metadata are stored in separate indexed tables; message and conversation payloads are serialized for forward-compatible domain round-tripping. Message writes and conversation activity updates run in one Room transaction.

Call `RoomChatRepository.recoverInterruptedMessages(now)` once during application startup to mark persisted DRAFT/STREAMING messages as INTERRUPTED after process death. Attachments store content URIs and metadata only, never inline binary data. Supply an app-scoped database instance; this module does not create hidden global singletons or perform I/O on the main thread.
