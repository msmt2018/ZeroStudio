# AI Chat Model

Provider-neutral, serializable conversation domain. Owns stable conversation/message identifiers, roles, lifecycle states, message parts, attachment references, token usage and paging/search result models.

No Android, Compose, provider adapter, database or legacy ChatAI dependency. Attachment records contain metadata and content references only; binary payloads belong in an attachment/blob store. The immutable message update helper supports persisted streaming responses.
