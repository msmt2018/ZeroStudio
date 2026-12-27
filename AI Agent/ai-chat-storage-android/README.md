# AI Chat Storage Android

Room-backed implementation of the provider-neutral ChatRepository. Conversation, message and attachment metadata are stored in separate indexed tables; message and conversation payloads are serialized for forward-compatible domain round-tripping. Message writes and conversation activity updates run in one Room transaction.

Call `RoomChatRepository.recoverInterruptedMessages(now)` once during application startup. It reads unfinished rows, updates both indexed columns and serialized domain payloads, and marks DRAFT/STREAMING messages as INTERRUPTED in a single transaction after process death. Attachments store content URIs and metadata only, never inline binary data.

The host application supplies an app-scoped `ChatDatabase` instance using `Room.databaseBuilder`. This module intentionally does not create a hidden singleton, use destructive migration fallback, or perform database I/O on the main thread. Room schema exports are configured under this module's `schemas/` directory.
