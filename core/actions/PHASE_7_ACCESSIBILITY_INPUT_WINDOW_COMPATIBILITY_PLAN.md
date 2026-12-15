# Phase 7/8 Production Plan — Accessibility/Input/Window

> ZeroStudio core/actions PR #632; production-source responsibility map. Test-source planning/development is explicitly deferred.

## Scope and source responsibilities

ActionTheme/ActionHapticFeedback/ActionMotion与所有Renderer逐文件按Interaction Design System核验。覆盖touch/stylus/mouse hover/right-click、keyboard/D-pad/Switch Access/TalkBack、focus、KeyDown repeat/KeyUp/chords、IME/Escape/Back、RTL/fontScale/contrast/Light-Dark-Dynamic-Custom/reduced motion/no haptic/48dp/fold-unfold/split-freeform/insets。状态不只靠颜色；haptic单一owner仅真实state transition；motion遵system policy。

## Implementation discipline

Documented names are candidates unless Tree/API audit confirms path and gap. Require a real owner, caller, consumer, context/revision, typed gateway, permission/idempotency, cancellation/error and lifecycle contract before creating a Provider. No Demo, placeholder, empty Provider, compatibility bridge or unbounded state. Feature mutations stay in resource-owner modules. This plan is not acceptance evidence.
