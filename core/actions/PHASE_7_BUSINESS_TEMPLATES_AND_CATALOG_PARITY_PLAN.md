# Phase 7/8 Production Plan — Business Templates/Catalog parity

> ZeroStudio core/actions PR #632; production-source responsibility map. Test-source planning/development is explicitly deferred.

## Scope and source responsibilities

Form/Filter/Settings/Properties/CommandDetails/SelectionManager/SplitPane/ToolWindow仅组装primitive；feature owner持state/validation/commit/persist。扩展ActionComponentCatalog/ActionTemplateCatalog/ActionTemplateDefinition/MaterialComponentCatalog/MaterialComponentVersion。Catalog条目关联真实path/purpose/state contract/host input/semantic-haptic-motion/consumer；不反射/KSP自动发现，不登记虚假source。覆盖dirty/readonly、large value、split resize、RTL keyboard、focus、fontScale/window resize。

## Implementation discipline

Documented names are candidates unless Tree/API audit confirms path and gap. Require a real owner, caller, consumer, context/revision, typed gateway, permission/idempotency, cancellation/error and lifecycle contract before creating a Provider. No Demo, placeholder, empty Provider, compatibility bridge or unbounded state. Feature mutations stay in resource-owner modules. This plan is not acceptance evidence.
