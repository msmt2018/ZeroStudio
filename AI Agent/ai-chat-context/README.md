# AI Chat Context

Provider-neutral context selection with explicit provenance, trust and sensitivity labels. The builder deduplicates identical content, orders items by priority and trust, reserves output/system/conversation/safety budgets, truncates only items that permit it, and reports omissions.

External/project/tool content remains untrusted data. `renderUntrusted` escapes nested delimiters and labels source/trust metadata; it is not a substitute for tool permission checks. The default token estimator is intentionally approximate; production runtime should inject the selected provider/model tokenizer when available.
