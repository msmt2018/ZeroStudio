# Flow Event Editor production Git-tree inventory

- Source tree ref: `main` audit baseline `d40762ae98356eecf7f81cf79d2f54a6780157fb`
- Kotlin subtree tree SHA: `051479ed5a98e23a811332370ab1d11595ed7c70`
- GitHub Trees API `truncated`: `false`
- Blob count: **140**
- Status meaning: `PRESENT_UNVERIFIED` means path/blob exists at the main baseline tree SHA; it does **not** assert source correctness, module compile success, real integration, or tests. `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` means the path existed in main baseline but is deleted in the PR #644 head.

## PR #644 branch-head inventory

- PR branch: `docs/flow-event-editor-mainline-audit`
- Editor subtree tree SHA after Runtime consumer identity addition: `bbac90587e458ec63083d8be8715e3eae9c7f306`
- GitHub Trees API `truncated`: `false`
- Current PR-head Kotlin blobs: **129**
- The 140-file main baseline below is retained as an audit record. The twelve paths marked `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` are absent from the current PR-head tree.

## Package counts

| Package directory | Kotlin blobs |
|---|---:|
| api | 21 |
| change | 4 |
| file | 1 |
| formatting | 1 |
| history | 3 |
| identity | 8 |
| intelligence | 4 |
| interaction | 5 |
| journal | 14 |
| language | 6 |
| lifecycle | 3 |
| model | 14 |
| processor | 8 |
| projection | 2 |
| recovery | 10 |
| rendering | 8 |
| save | 4 |
| search | 3 |
| state | 2 |
| stream | 10 |
| structure | 4 |
| transaction | 5 |
| **Total** | **140** |

The main baseline's 140 paths include 128 paths represented in the implementation ledger and 12 superseded paths removed by PR #644 after source/reference review. The PR branch now contains 129 Kotlin production files matching the 129-row implementation ledger. One additional PR-head-only file, `identity/DocumentConsumerId.kt`, was added after the 12-path cleanup to provide a real Editor-owned consumer registration identity. This file remains a frozen inventory of the pre-cleanup main baseline; presence is not correctness or verification. See `EDITOR_EVENT_SOURCE_MAP_STATUS.md` and Editor plan §28.

## Complete path inventory

- `com/zerostudio/idea/flow/event/editor/api/DocumentEventPublisher.kt` — `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` — blob `8b2d577bf6d8d9c0cb13c70fab8bec4ecf50f3bc`
- `com/zerostudio/idea/flow/event/editor/api/DocumentEventSubscriber.kt` — `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` — blob `3404e0f8f2118d67ae0baea521e91624968f4b73`
- `com/zerostudio/idea/flow/event/editor/api/EditorChangePublisher.kt` — `PRESENT_UNVERIFIED` — blob `40e67f98f665a5ca8b0a28d9a9c3b2c91a70549d`
- `com/zerostudio/idea/flow/event/editor/api/EditorChangeSubscriber.kt` — `PRESENT_UNVERIFIED` — blob `90fafa3192ccf5ead6919c5ecefd25d88c85f25f`
- `com/zerostudio/idea/flow/event/editor/api/EditorDocumentLifecycleEventAdapter.kt` — `PRESENT_UNVERIFIED` — blob `67c3f697bf2e9bace1be52d3c3bce3981fc61d3a`
- `com/zerostudio/idea/flow/event/editor/api/EditorDocumentLifecycleTopics.kt` — `PRESENT_UNVERIFIED` — blob `e9a5b2610ad22feb28b4f8c4626a7527d7c02cb6`
- `com/zerostudio/idea/flow/event/editor/api/EditorEventAdapter.kt` — `PRESENT_UNVERIFIED` — blob `3265e520dc77263454b5584fb687a62c42bb7d71`
- `com/zerostudio/idea/flow/event/editor/api/EditorEventPublisher.kt` — `PRESENT_UNVERIFIED` — blob `8ac9b8de70d75cee753bf0da3eb3b2b036140676`
- `com/zerostudio/idea/flow/event/editor/api/EditorEventSubscriber.kt` — `PRESENT_UNVERIFIED` — blob `1a4c148270def39e09e2568dc8b23527999ffc2f`
- `com/zerostudio/idea/flow/event/editor/api/EditorEventTopics.kt` — `PRESENT_UNVERIFIED` — blob `49a1dcabc808d5c7a2e07eaaa68a79d5642c5816`
- `com/zerostudio/idea/flow/event/editor/api/EditorFileTopics.kt` — `PRESENT_UNVERIFIED` — blob `2804aecf27a16789f3f8d9dc13db335a02cebfa9`
- `com/zerostudio/idea/flow/event/editor/api/EditorFormattingTopics.kt` — `PRESENT_UNVERIFIED` — blob `575595bccb850650a29549997806bdf22d23a705`
- `com/zerostudio/idea/flow/event/editor/api/EditorHistoryTopics.kt` — `PRESENT_UNVERIFIED` — blob `1133e936db7e28f3dfceaea0294029f17b028513`
- `com/zerostudio/idea/flow/event/editor/api/EditorIntelligenceTopics.kt` — `PRESENT_UNVERIFIED` — blob `158e89aaaaa671baccbe8a198acef70f815eddb7`
- `com/zerostudio/idea/flow/event/editor/api/EditorInteractionTopics.kt` — `PRESENT_UNVERIFIED` — blob `b342298851296566580f97f5dfd720bc155bbdc5`
- `com/zerostudio/idea/flow/event/editor/api/EditorLanguageTopics.kt` — `PRESENT_UNVERIFIED` — blob `193ce4a0bb1aabf23b7135f71c642a28a149e7ac`
- `com/zerostudio/idea/flow/event/editor/api/EditorPersistenceTopics.kt` — `PRESENT_UNVERIFIED` — blob `3b1edd6fe0f00e06a2339641da2f603e24e3d0ef`
- `com/zerostudio/idea/flow/event/editor/api/EditorProtocolCapabilities.kt` — `PRESENT_UNVERIFIED` — blob `e216635ca02343fb3085c296c4b2a758009aced0`
- `com/zerostudio/idea/flow/event/editor/api/EditorRenderTopics.kt` — `PRESENT_UNVERIFIED` — blob `61a48a6550fc98c33544f3afbe23a3de85eb4b47`
- `com/zerostudio/idea/flow/event/editor/api/EditorSearchTopics.kt` — `PRESENT_UNVERIFIED` — blob `529164aa4b257f76496b73079e94e00b394676a6`
- `com/zerostudio/idea/flow/event/editor/api/EditorStructureTopics.kt` — `PRESENT_UNVERIFIED` — blob `dee8f0da4b13d94b397ab70706938b818658e96a`
- `com/zerostudio/idea/flow/event/editor/change/DocumentChangeBatch.kt` — `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` — blob `17067929b4a518e5541f33ad710e834d64360f3b`
- `com/zerostudio/idea/flow/event/editor/change/DocumentChangeProcessor.kt` — `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` — blob `b7c5d6372d4fa954748449718c8b7e8686c8e737`
- `com/zerostudio/idea/flow/event/editor/change/DocumentChangeSequencer.kt` — `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` — blob `83c2985b6bc01df170b2d064e139ffda661016ac`
- `com/zerostudio/idea/flow/event/editor/change/DocumentVersionValidator.kt` — `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` — blob `05ae1a2b1fae9373cda4ae8bc6eb84a75883b889`
- `com/zerostudio/idea/flow/event/editor/file/EditorFileEvents.kt` — `PRESENT_UNVERIFIED` — blob `7e938b4076b47dd2a32620d0435c1c07be9ff0ae`
- `com/zerostudio/idea/flow/event/editor/formatting/EditorFormattingEvents.kt` — `PRESENT_UNVERIFIED` — blob `2867e981ee02ccdc524eec47babf214fed958f80`
- `com/zerostudio/idea/flow/event/editor/history/EditorHistoryEvents.kt` — `PRESENT_UNVERIFIED` — blob `cfaa910e89a4f64633def15074c669881c285ae0`
- `com/zerostudio/idea/flow/event/editor/history/HistoryRevisionMapper.kt` — `PRESENT_UNVERIFIED` — blob `b88bda83a42de863c0b67f5a7cfd510131d43994`
- `com/zerostudio/idea/flow/event/editor/history/UndoRedoCommitBridge.kt` — `PRESENT_UNVERIFIED` — blob `e5c0b7cc930180dcd0082e1b6fd762ae8b7ace36`
- `com/zerostudio/idea/flow/event/editor/identity/DocumentMetadataRevision.kt` — `PRESENT_UNVERIFIED` — blob `9afe5d99505920058919916b694949a26173c450`
- `com/zerostudio/idea/flow/event/editor/identity/DocumentRevision.kt` — `PRESENT_UNVERIFIED` — blob `62d7fc54cc3e9c09168e854fa9c364f490cc9ea2`
- `com/zerostudio/idea/flow/event/editor/identity/DocumentSequence.kt` — `PRESENT_UNVERIFIED` — blob `b383dbd55489cf923ddba9271c735effb42f80ee`
- `com/zerostudio/idea/flow/event/editor/identity/EditorProtocolIdentityMapper.kt` — `PRESENT_UNVERIFIED` — blob `f30ba51a5cc1d16fe652aa9e742938710480dec1`
- `com/zerostudio/idea/flow/event/editor/identity/EditorViewRevision.kt` — `PRESENT_UNVERIFIED` — blob `024d2d086ebf2aaac8edc7d125bbf22dfda1f9c5`
- `com/zerostudio/idea/flow/event/editor/identity/LanguageConfigRevision.kt` — `PRESENT_UNVERIFIED` — blob `20b98818c4dcc3c8caaef4c31dd450894daa9466`
- `com/zerostudio/idea/flow/event/editor/identity/StreamGeneration.kt` — `PRESENT_UNVERIFIED` — blob `2b56527f1ad24632cb7c17725506a79bd8195dde`
- `com/zerostudio/idea/flow/event/editor/identity/TransactionId.kt` — `PRESENT_UNVERIFIED` — blob `4106da0ea6d91eea2f9cdb7146d1e2c45ecf5944`
- `com/zerostudio/idea/flow/event/editor/intelligence/CodeActionEvents.kt` — `PRESENT_UNVERIFIED` — blob `1cb62b709428f239f4a79d40a7b4b94b5e4fdec4`
- `com/zerostudio/idea/flow/event/editor/intelligence/CompletionEvents.kt` — `PRESENT_UNVERIFIED` — blob `f49267f2a1c0f4de1a4b67c0a1311d7385b361c2`
- `com/zerostudio/idea/flow/event/editor/intelligence/EditorIntelligenceEvents.kt` — `PRESENT_UNVERIFIED` — blob `11d4ee5200b723f720480cd7cbdfdb7db626bde4`
- `com/zerostudio/idea/flow/event/editor/intelligence/HoverNavigationEvents.kt` — `PRESENT_UNVERIFIED` — blob `2a3f6f83eaa76f157f335a70b3cf7be446784543`
- `com/zerostudio/idea/flow/event/editor/interaction/EditorCursorEvents.kt` — `PRESENT_UNVERIFIED` — blob `ec17484400a51af74c609f7f73fc00ed13a4751d`
- `com/zerostudio/idea/flow/event/editor/interaction/EditorInputCompositionEvents.kt` — `PRESENT_UNVERIFIED` — blob `b1e6630b8a57f7987765a5cf5f1d18b33604ad10`
- `com/zerostudio/idea/flow/event/editor/interaction/EditorInteractionEvents.kt` — `PRESENT_UNVERIFIED` — blob `1811a13c721a5f146b4670f5ed57a668bf53d5bb`
- `com/zerostudio/idea/flow/event/editor/interaction/EditorSelectionEvents.kt` — `PRESENT_UNVERIFIED` — blob `fddd6bcb04dc037e4c8cb17a4c690149b5508b58`
- `com/zerostudio/idea/flow/event/editor/interaction/EditorViewportEvents.kt` — `PRESENT_UNVERIFIED` — blob `64acd78ffac6bf77b77459e2ba3384bfb6b5630b`
- `com/zerostudio/idea/flow/event/editor/journal/DocumentChangeJournal.kt` — `PRESENT_UNVERIFIED` — blob `b544c35cce02e2cbfed4c1c49d77b5cc0c1cd720`
- `com/zerostudio/idea/flow/event/editor/journal/InMemoryDocumentChangeJournal.kt` — `PRESENT_UNVERIFIED` — blob `f95abef8aeb2b2eee500f714e7420a3f854487ea`
- `com/zerostudio/idea/flow/event/editor/journal/JournalAppendResult.kt` — `PRESENT_UNVERIFIED` — blob `55cddb7a5511d8acd4bc59c7651f8253d1cd679f`
- `com/zerostudio/idea/flow/event/editor/journal/JournalCheckpoint.kt` — `PRESENT_UNVERIFIED` — blob `7c63794b47e83dc79d5a4c812834e0c271601a70`
- `com/zerostudio/idea/flow/event/editor/journal/JournalCursor.kt` — `PRESENT_UNVERIFIED` — blob `e285e36c0ab66ab438915720696624ea70b32938`
- `com/zerostudio/idea/flow/event/editor/journal/JournalEntry.kt` — `PRESENT_UNVERIFIED` — blob `0c6d2726ac2f6f15656740b44422d26f49e01f47`
- `com/zerostudio/idea/flow/event/editor/journal/JournalIntegrity.kt` — `PRESENT_UNVERIFIED` — blob `65a0ed39dc45d8efd63fb7547b99f1e9d30d3bb7`
- `com/zerostudio/idea/flow/event/editor/journal/JournalModels.kt` — `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` — blob `4dc47407a26b7144f684d7f6335b1921b6e01ba5`
- `com/zerostudio/idea/flow/event/editor/journal/JournalReplayCoordinator.kt` — `PRESENT_UNVERIFIED` — blob `77507a4d5b6dfc9bae9dc70be8f6a1a20071d138`
- `com/zerostudio/idea/flow/event/editor/journal/JournalReplayOutcome.kt` — `PRESENT_UNVERIFIED` — blob `39134bdd89bd2d1ef1640d501c563b2fb3414e6c`
- `com/zerostudio/idea/flow/event/editor/journal/JournalReplayPage.kt` — `PRESENT_UNVERIFIED` — blob `9ffd904c5a46c7eb62c5ececdb349af1186df3da`
- `com/zerostudio/idea/flow/event/editor/journal/JournalReplayRequest.kt` — `PRESENT_UNVERIFIED` — blob `9b95555ca134f36125a673c02cb37a6c1019669c`
- `com/zerostudio/idea/flow/event/editor/journal/JournalRetentionPolicy.kt` — `PRESENT_UNVERIFIED` — blob `98255bd4509ed57613b760d25106f020c94ed6cb`
- `com/zerostudio/idea/flow/event/editor/journal/JournalStorageAdapter.kt` — `PRESENT_UNVERIFIED` — blob `1bb8742dac28253647d138dd265648987f2d91fb`
- `com/zerostudio/idea/flow/event/editor/language/AnalysisRevisionGate.kt` — `PRESENT_UNVERIFIED` — blob `dcbfe7178aa4d7012c0b356f323f06b69183763d`
- `com/zerostudio/idea/flow/event/editor/language/DiagnosticEvents.kt` — `PRESENT_UNVERIFIED` — blob `9ad33115b640d72c18619eb819098479af3a0541`
- `com/zerostudio/idea/flow/event/editor/language/EditorLanguageEvents.kt` — `PRESENT_UNVERIFIED` — blob `98647340968d13278d9a1d53dd850b34e9c18d23`
- `com/zerostudio/idea/flow/event/editor/language/LexerParserEvents.kt` — `PRESENT_UNVERIFIED` — blob `59c1d07c3eb49240b4deeb084a7968f7f7934b0d`
- `com/zerostudio/idea/flow/event/editor/language/SemanticTokenEvents.kt` — `PRESENT_UNVERIFIED` — blob `0a884a8107b3e5ae706ba0a72424ca867746c9a8`
- `com/zerostudio/idea/flow/event/editor/language/SyntaxHighlightEvents.kt` — `PRESENT_UNVERIFIED` — blob `9c8e6695eef8d3f0ac15bd08174b4b7d4e7a5575`
- `com/zerostudio/idea/flow/event/editor/lifecycle/DocumentEventScope.kt` — `PRESENT_UNVERIFIED` — blob `97aea056e5f0f25f53798bb774befaab6b444353`
- `com/zerostudio/idea/flow/event/editor/lifecycle/EditorDocumentLifecycleEvents.kt` — `PRESENT_UNVERIFIED` — blob `5a87a8b238beb146cbfc228a1f4b060dbf4e6c41`
- `com/zerostudio/idea/flow/event/editor/lifecycle/EditorInstanceEventScope.kt` — `PRESENT_UNVERIFIED` — blob `9b21aad808252db2f8d3172ec641722ab2351f95`
- `com/zerostudio/idea/flow/event/editor/model/ChangePayloadReference.kt` — `PRESENT_UNVERIFIED` — blob `15351c89db6436ded256db93c7876422c35faa62`
- `com/zerostudio/idea/flow/event/editor/model/ChangePayloadStore.kt` — `PRESENT_UNVERIFIED` — blob `f85ec0cc1ad4e8f69ee91a8fa6548c25df877f36`
- `com/zerostudio/idea/flow/event/editor/model/CommitOrigin.kt` — `PRESENT_UNVERIFIED` — blob `fd3b98216dcf4a709848a6dc1d3e60f2c6298637`
- `com/zerostudio/idea/flow/event/editor/model/DocumentChange.kt` — `PRESENT_UNVERIFIED` — blob `6486ddf1338e093e610143390d49f138237ab1b8`
- `com/zerostudio/idea/flow/event/editor/model/DocumentChangeBatch.kt` — `PRESENT_UNVERIFIED` — blob `fe00f87e942eca228f49e2d8b1cf6e3bede54fe9`
- `com/zerostudio/idea/flow/event/editor/model/DocumentSnapshotDescriptor.kt` — `PRESENT_UNVERIFIED` — blob `c36dd466f46155f28b172012e8d3b6136777d120`
- `com/zerostudio/idea/flow/event/editor/model/DocumentTransaction.kt` — `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` — blob `3b5215ad1fa3fa6023189baa37fe1c726191f4d7`
- `com/zerostudio/idea/flow/event/editor/model/DocumentVersion.kt` — `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` — blob `0a6f9e1d85fde28d3f6f410afe0ff9828c0acfd0`
- `com/zerostudio/idea/flow/event/editor/model/EditorPayloadLimits.kt` — `PRESENT_UNVERIFIED` — blob `a2d1f671caa0020a8231ba5d7c511b053494e7ec`
- `com/zerostudio/idea/flow/event/editor/model/TextByteRange.kt` — `PRESENT_UNVERIFIED` — blob `62929d47e066dee1a086cf2ab4e22864f14d0e9c`
- `com/zerostudio/idea/flow/event/editor/model/TextEdit.kt` — `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` — blob `fca383e2e9bfa7e73f456b63fedac59d22e23ea9`
- `com/zerostudio/idea/flow/event/editor/model/TextEditDescriptor.kt` — `PRESENT_UNVERIFIED` — blob `ec516a82d5d0759be0816a1a8e104678432ba830`
- `com/zerostudio/idea/flow/event/editor/model/TransactionPayloadBudget.kt` — `PRESENT_UNVERIFIED` — blob `3dbd439f8120fb978a8872201b81909f312e2d95`
- `com/zerostudio/idea/flow/event/editor/model/Utf8ByteLength.kt` — `PRESENT_UNVERIFIED` — blob `7608ef140ede6673eeea6c5fbca3742f55f5f208`
- `com/zerostudio/idea/flow/event/editor/processor/ChangeApplyResult.kt` — `PRESENT_UNVERIFIED` — blob `057ce8c5a2ef02d4a58d6d41d5c340ab5288ec07`
- `com/zerostudio/idea/flow/event/editor/processor/ChangeContinuityValidator.kt` — `PRESENT_UNVERIFIED` — blob `cce1aca73bc1e6fc6e887ebd2cb719f4e3dca116`
- `com/zerostudio/idea/flow/event/editor/processor/ConsumerRevisionState.kt` — `PRESENT_UNVERIFIED` — blob `3c0820e2a5a2be2b9ea317ccb74c4447785c7fa6`
- `com/zerostudio/idea/flow/event/editor/processor/DocumentChangeApplier.kt` — `PRESENT_UNVERIFIED` — blob `7b2080d568959a878b9802effed165c32315560f`
- `com/zerostudio/idea/flow/event/editor/processor/DocumentChangeProcessor.kt` — `PRESENT_UNVERIFIED` — blob `d8826bc7898f6579c2a6d66dbea46f95ff0df758`
- `com/zerostudio/idea/flow/event/editor/processor/DocumentRecoveryRequirement.kt` — `PRESENT_UNVERIFIED` — blob `190ff3a8f35dc93c2a563e0fd7d1c96f0e378f8f`
- `com/zerostudio/idea/flow/event/editor/processor/DuplicateChangeGuard.kt` — `PRESENT_UNVERIFIED` — blob `043ef97caa832267c9177bba7089523ca63e116e`
- `com/zerostudio/idea/flow/event/editor/processor/RevisionGapDetector.kt` — `PRESENT_UNVERIFIED` — blob `ff8757dcd7a89bdf04bdf124f376c964a7ff9226`
- `com/zerostudio/idea/flow/event/editor/projection/EditorSessionStateProjection.kt` — `PRESENT_UNVERIFIED` — blob `d1fdc9eebb2199f832679c68c98018e0209ed295`
- `com/zerostudio/idea/flow/event/editor/projection/EditorSessionStateSource.kt` — `PRESENT_UNVERIFIED` — blob `a4bf1ec5ed282cb9f7312724cb92eab1eceeefc4`
- `com/zerostudio/idea/flow/event/editor/recovery/DocumentConsumerCursorRebaser.kt` — `PRESENT_UNVERIFIED` — blob `d5bb25e1a9b91f6d1703dba01c56a7a0b81026f7`
- `com/zerostudio/idea/flow/event/editor/recovery/DocumentResyncCoordinator.kt` — `PRESENT_UNVERIFIED` — blob `7e29a7b412240a3f8408006b05baa5142f90fdb1`
- `com/zerostudio/idea/flow/event/editor/recovery/DocumentResyncRequest.kt` — `PRESENT_UNVERIFIED` — blob `98d677dcb78467b33c5a8616a6b57befdcba48a9`
- `com/zerostudio/idea/flow/event/editor/recovery/DocumentResyncSession.kt` — `PRESENT_UNVERIFIED` — blob `0a566505f8ff96318358817cdc138f2eb8cc7ecf`
- `com/zerostudio/idea/flow/event/editor/recovery/DocumentSnapshotInstaller.kt` — `PRESENT_UNVERIFIED` — blob `e6371a2f83a9f8a37566a7f5a623a810384ba567`
- `com/zerostudio/idea/flow/event/editor/recovery/DocumentSnapshotLease.kt` — `PRESENT_UNVERIFIED` — blob `ff4966303bb5b33930af856c2b0656f77ca0c706`
- `com/zerostudio/idea/flow/event/editor/recovery/DocumentSnapshotProvider.kt` — `PRESENT_UNVERIFIED` — blob `2a73d09edcbc3b39cf16c6be76a506c5b6d65871`
- `com/zerostudio/idea/flow/event/editor/recovery/ExternalChangeReconciler.kt` — `PRESENT_UNVERIFIED` — blob `f00e358cc434ea1e4721e18526f38e16b1d6ebba`
- `com/zerostudio/idea/flow/event/editor/recovery/ResyncResult.kt` — `PRESENT_UNVERIFIED` — blob `9ab68cc22ccb159cf065ce17bad879ab0e879017`
- `com/zerostudio/idea/flow/event/editor/recovery/SnapshotRevisionValidator.kt` — `PRESENT_UNVERIFIED` — blob `4a7ff6795c51c395796f718584d7b241b3c9a0a4`
- `com/zerostudio/idea/flow/event/editor/rendering/EditorLayoutEvents.kt` — `PRESENT_UNVERIFIED` — blob `8ce986795b485b7bee1aec2615b440c47f275ae1`
- `com/zerostudio/idea/flow/event/editor/rendering/EditorRenderEvents.kt` — `PRESENT_UNVERIFIED` — blob `ff4f04417434a0a486b723386256cb47e2b4b04b`
- `com/zerostudio/idea/flow/event/editor/rendering/EditorVisualEvent.kt` — `PRESENT_UNVERIFIED` — blob `c6a4d7305d71c01fdbac7233a2be05ae24251ea1`
- `com/zerostudio/idea/flow/event/editor/rendering/LayoutRevision.kt` — `PRESENT_UNVERIFIED` — blob `feabc651777308c8fce0461f36666dac41517e63`
- `com/zerostudio/idea/flow/event/editor/rendering/RenderGeneration.kt` — `PRESENT_UNVERIFIED` — blob `12e26af9f0ee0f02d36f848d597117742dfb40a8`
- `com/zerostudio/idea/flow/event/editor/rendering/RenderInvalidationCoalescer.kt` — `PRESENT_UNVERIFIED` — blob `ad305c490e9f529b6490a9b814b2ae7fd9008a87`
- `com/zerostudio/idea/flow/event/editor/rendering/RenderRevisionGate.kt` — `PRESENT_UNVERIFIED` — blob `553e2c5aeb2dac3bf0fcf22a85b129b585104963`
- `com/zerostudio/idea/flow/event/editor/rendering/VisibleRangeSubscription.kt` — `PRESENT_UNVERIFIED` — blob `e41c7eef5673ceb9d254ceb0530926ef9ddf0db9`
- `com/zerostudio/idea/flow/event/editor/save/DocumentSaveCoordinator.kt` — `PRESENT_UNVERIFIED` — blob `5d4d14c1b287fb1c73e6399ca1b458af96c1ab3e`
- `com/zerostudio/idea/flow/event/editor/save/DocumentSaveEventBridge.kt` — `PRESENT_UNVERIFIED` — blob `207bdd048926b3e9d2afeae7787ab270f198775c`
- `com/zerostudio/idea/flow/event/editor/save/EditorSaveEvents.kt` — `PRESENT_UNVERIFIED` — blob `32614021f87c130aff5aa9564e87734c1779db75`
- `com/zerostudio/idea/flow/event/editor/save/SaveRevisionTracker.kt` — `PRESENT_UNVERIFIED` — blob `8fc5e115f5a8ac334d406e0a3b74efef8c893c4a`
- `com/zerostudio/idea/flow/event/editor/search/EditorIndexInvalidation.kt` — `PRESENT_UNVERIFIED` — blob `3604550358d473063e118b4195403105f0050be1`
- `com/zerostudio/idea/flow/event/editor/search/EditorReplaceEvents.kt` — `PRESENT_UNVERIFIED` — blob `8bed5d95d32f9c2358bb658284c0892e9547268a`
- `com/zerostudio/idea/flow/event/editor/search/EditorSearchEvents.kt` — `PRESENT_UNVERIFIED` — blob `1f25f0f88d69cb069958d6c98861c3ca3024d78e`
- `com/zerostudio/idea/flow/event/editor/state/EditorInstanceState.kt` — `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` — blob `5cbdc0ad908370977beda6cb3bde84655466db63`
- `com/zerostudio/idea/flow/event/editor/state/EditorStateStore.kt` — `PRESENT_MAIN_BASELINE_REMOVED_IN_PR644` — blob `2acfea86cc57be6fcd01503aa8e60344bddddd7f`
- `com/zerostudio/idea/flow/event/editor/stream/DocumentChangeDispatcher.kt` — `PRESENT_UNVERIFIED` — blob `0336171fe3ec2340f050228526fef0d2acbccaee`
- `com/zerostudio/idea/flow/event/editor/stream/DocumentChangeStream.kt` — `PRESENT_UNVERIFIED` — blob `6982b46a5dda2d8e59628c51a29257bff731574c`
- `com/zerostudio/idea/flow/event/editor/stream/DocumentConsumerCursor.kt` — `PRESENT_UNVERIFIED` — blob `985d423905576c8a19ed6fcb7b0a2b010aacdcb5`
- `com/zerostudio/idea/flow/event/editor/stream/DocumentConsumerRegistration.kt` — `PRESENT_UNVERIFIED` — blob `f13955c4a2d1133e4091a084f7f84d3973c52102`
- `com/zerostudio/idea/flow/event/editor/stream/DocumentStreamClosePolicy.kt` — `PRESENT_UNVERIFIED` — blob `748669ac548fd217c9992aa1ef06389e1aac2a0b`
- `com/zerostudio/idea/flow/event/editor/stream/DocumentStreamConfig.kt` — `PRESENT_UNVERIFIED` — blob `2f641211a8fa6fb138869ec3766f241e4d7dcf6b`
- `com/zerostudio/idea/flow/event/editor/stream/DocumentStreamConsumerCursorRebaser.kt` — `PRESENT_UNVERIFIED` — blob `c43e16efbd6a4111c9d424845d9cae9a8d0ae103`
- `com/zerostudio/idea/flow/event/editor/stream/DocumentStreamRegistry.kt` — `PRESENT_UNVERIFIED` — blob `b375d2cd26297ea809d446634b593749ba2cf380`
- `com/zerostudio/idea/flow/event/editor/stream/DocumentStreamState.kt` — `PRESENT_UNVERIFIED` — blob `1fd5ba780a66f8f04b919d826ab459c38876ea47`
- `com/zerostudio/idea/flow/event/editor/stream/EditorStreamHandle.kt` — `PRESENT_UNVERIFIED` — blob `d887b64793e673fe33bc8fe20b121106644dcace`
- `com/zerostudio/idea/flow/event/editor/structure/EditorFoldingEvents.kt` — `PRESENT_UNVERIFIED` — blob `be7f1a8cb813ed7dafd84ccd4895eec2ace40c50`
- `com/zerostudio/idea/flow/event/editor/structure/EditorNavigationEvents.kt` — `PRESENT_UNVERIFIED` — blob `f0afdfc58eb7277e5012cb822a360f158e5699b2`
- `com/zerostudio/idea/flow/event/editor/structure/EditorStructureEvents.kt` — `PRESENT_UNVERIFIED` — blob `7a3ea01c2e53ba14290490e5eb25bac3af20cb1c`
- `com/zerostudio/idea/flow/event/editor/structure/EditorSymbolEvents.kt` — `PRESENT_UNVERIFIED` — blob `02bb3a7cb1c22ee3f7f66be29b8368e44a94e977`
- `com/zerostudio/idea/flow/event/editor/transaction/CommittedTransactionInput.kt` — `PRESENT_UNVERIFIED` — blob `cfafdd360ac1b508b9f6a7fe8b446b952edd7da2`
- `com/zerostudio/idea/flow/event/editor/transaction/CommittedTransactionMapper.kt` — `PRESENT_UNVERIFIED` — blob `ca2d06232decdc7f562dc4ac87a937671dffe69b`
- `com/zerostudio/idea/flow/event/editor/transaction/TransactionBatcher.kt` — `PRESENT_UNVERIFIED` — blob `3190dbaebed9bf200c5f1785c21443b615839e41`
- `com/zerostudio/idea/flow/event/editor/transaction/TransactionOrdering.kt` — `PRESENT_UNVERIFIED` — blob `bc929783ad1bc7f05af1f2f2a3076b120599ba72`
- `com/zerostudio/idea/flow/event/editor/transaction/TransactionRecordValidator.kt` — `PRESENT_UNVERIFIED` — blob `7cc51ec4cb558f712d149a8ec46d949eb4073fba`

## Audit notes

This list is a path-and-blob inventory only. The next review must inspect responsibilities and usage, identify stale duplicate APIs / plan targets, and validate actual integration owner connections. Editor tests remain prohibited until the production source map and plan are completed and reconciled.


## PR #644 additions after the mainline cleanup checkpoint

The current PR head adds one Kotlin production source after the original 128-file reconciliation:

- `com/zerostudio/idea/flow/event/editor/identity/DocumentConsumerId.kt` — `PRESENT_UNVERIFIED` — blob `3990ef08fb7ff69255b77fae05d8c87e454687f0`.

The exact current Editor subtree SHA is `bbac90587e458ec63083d8be8715e3eae9c7f306`, with 129 Kotlin blobs and `truncated=false`. The original 140-file list above remains the frozen main-baseline inventory; the added identity is PR-head-only and must not be inserted into the historical main inventory.


## Exact PR #644 head refresh after payload-retention source increment — 2026-12-15

- PR head: `b371bda79e198fc1798c60d7ab228e6df8fe09d3`.
- Editor Kotlin subtree SHA: `f4726150247afd7b59526a6ca55813ae0924c369`.
- Git Trees API: `truncated=false`; Kotlin production blobs: **130**.
- New PR-head-only source: `journal/ChangePayloadRetention.kt` (blob presence reconciled; implementation remains source-unverified).
- The 140-file main baseline and 12 superseded-path history remain unchanged. Current PR-head count is 130, not 129.
- No Editor test source or test plan was added.


## Dispatcher consistency update — 2026-12-15

`DocumentChangeDispatcher` now classifies `PAYLOAD_UNAVAILABLE` as committed-but-unjournaled, records the failed batch without live delivery, and marks the journal out of sync. This prevents live stream progress from outrunning journal replay continuity. Current PR head `b371bda79e198fc1798c60d7ab228e6df8fe09d3`; Editor subtree `f4726150247afd7b59526a6ca55813ae0924c369`; 130 Kotlin blobs; `truncated=false`.


## Closed-journal replay guard — 2026-12-15

The in-memory journal now rejects replay after close with `JournalReplayResult.JournalClosed`; cursorAt may still resolve cursor metadata, but replayAfter returns JournalClosed and checkpoint lookup returns null. Replay coordination maps closure to `SnapshotRequiredReason.JOURNAL_CLOSED`, so payload pins may be released without leaving a replay API that returns unpinned references. Current PR head `d3a336718aa218ad813bb698d621210e4386df2d`; Editor subtree `f4726150247afd7b59526a6ca55813ae0924c369`; 130 Kotlin blobs; `truncated=false`.


### Cursor metadata after close — clarification

The journal may still resolve a cursor from its retained in-memory metadata after close; this does not authorize replay. `replayAfter` is the authoritative closed-state gate and returns `JournalReplayResult.JournalClosed`, while checkpoint lookup returns null. This lets the replay coordinator distinguish a closed journal from an expired cursor and fall back to snapshot recovery without exposing unpinned payload entries. Current Editor subtree SHA: `f4726150247afd7b59526a6ca55813ae0924c369` (130 Kotlin blobs, `truncated=false`).
