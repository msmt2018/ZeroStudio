package com.intellij.openapi.util;

import android.util.Log;

import com.intellij.openapi.Disposable;
import com.intellij.util.IncorrectOperationException;
import com.intellij.util.SmartList;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Predicate;

public final class ObjectTree {

    private static final String TAG = "ZeroStudio.Disposer";

    private final Map<Disposable, ObjectNode> objectToParentNode =
            new IdentityHashMap<>();
    private final WeakIdentityMap<Disposable, Throwable> disposedObjects =
            new WeakIdentityMap<>();
    private static final Throwable UNKNOWN_TRACE = new Throwable();
    private final ObjectNode rootNode = ObjectNode.createRootNode();
    private static final ThreadLocal<Throwable> TOPMOST_DISPOSE_TRACE =
            new ThreadLocal<>();

    void register(Disposable parent, Disposable child) {
        if (parent == child) {
            throw new IllegalArgumentException(
                    "Cannot register a disposable to itself: " + parent
            );
        }

        if (!tryRegister(parent, child)) {
            throw new IncorrectOperationException(
                    "Parent has already been disposed; child cannot be registered: "
                            + child,
                    getDisposalTrace(parent)
            );
        }
    }

    private ObjectNode getParentNode(Disposable object) {
        ObjectNode node = objectToParentNode.get(object);
        return node != null ? node : rootNode;
    }

    boolean tryRegister(Disposable parent, Disposable child) {
        List<Disposable> toDispose = null;
        boolean success = false;

        synchronized (getTreeLock()) {
            if (isDisposed(parent)) {
                toDispose = collectStrandedChild(child);
            } else {
                if (parent == child) {
                    throw new IllegalArgumentException(
                            "Cannot register a disposable to itself: " + parent
                    );
                }

                disposedObjects.remove(child);
                if (child instanceof Disposer.CheckedDisposableImpl) {
                    ((Disposer.CheckedDisposableImpl) child).setDisposed(false);
                }

                ObjectNode grandparentNode = getParentNode(parent);
                boolean parentNodeWasNew =
                        grandparentNode.findChildNode(parent) == null;
                ObjectNode parentNode =
                        grandparentNode.findOrCreateChildNode(parent);

                ObjectNode oldChildParent = getParentNode(child);
                boolean childNodeWasNew =
                        oldChildParent.findChildNode(child) == null;
                ObjectNode childNode =
                        oldChildParent.moveChildNodeToOtherParent(
                                child,
                                parentNode
                        );

                objectToParentNode.put(child, parentNode);
                if (childNode.getObject() != child) {
                    throw new IllegalStateException(
                            "Disposable tree identity invariant violated"
                    );
                }

                checkWasNotAddedAlreadyAsChild(parentNode, childNode);

                if (isDisposed(parent)) {
                    Throwable trace = Disposer.isDebugMode()
                            ? new Throwable()
                            : null;
                    toDispose = new ArrayList<>();

                    childNode.removeChildNodesRecursively(
                            toDispose, this, trace, null
                    );
                    for (Disposable disposable : toDispose) {
                        objectToParentNode.remove(disposable);
                    }

                    if (childNodeWasNew) {
                        parentNode.removeChildNode(childNode);
                        objectToParentNode.remove(child);
                        if (rememberDisposedTrace(child, trace) == null) {
                            toDispose.add(child);
                        }
                    } else {
                        parentNode.moveChildNodeToOtherParent(
                                child, oldChildParent
                        );
                        if (oldChildParent == rootNode) {
                            objectToParentNode.remove(child);
                        } else {
                            objectToParentNode.put(child, oldChildParent);
                        }
                    }

                    if (parentNodeWasNew) {
                        grandparentNode.removeChildNode(parentNode);
                    }
                    markCheckedDisposed(toDispose);
                } else {
                    success = true;
                }
            }
        }

        if (toDispose != null && !toDispose.isEmpty()) {
            disposeStrandedList(toDispose);
        }
        return success;
    }

    private List<Disposable> collectStrandedChild(Disposable child) {
        ObjectNode currentParent = getParentNode(child);
        ObjectNode childNode = currentParent.findChildNode(child);
        if (childNode == null) {
            return Collections.emptyList();
        }

        Throwable trace = Disposer.isDebugMode()
                ? new Throwable()
                : null;
        List<Disposable> collected = new ArrayList<>();
        childNode.removeChildNodesRecursively(
                collected, this, trace, null
        );
        currentParent.removeChildNode(childNode);

        for (Disposable descendant : collected) {
            objectToParentNode.remove(descendant);
        }
        objectToParentNode.remove(child);

        if (rememberDisposedTrace(child, trace) == null) {
            collected.add(child);
        }
        markCheckedDisposed(collected);
        return collected;
    }

    private static void markCheckedDisposed(List<Disposable> disposables) {
        for (Disposable disposable : disposables) {
            if (disposable instanceof Disposer.CheckedDisposableImpl) {
                ((Disposer.CheckedDisposableImpl) disposable).setDisposed(true);
            }
        }
    }

    private static void disposeStrandedList(List<Disposable> toDispose) {
        List<Throwable> exceptions = null;

        for (int i = toDispose.size() - 1; i >= 0; i--) {
            Disposable disposable = toDispose.get(i);
            if (disposable instanceof Disposable.Parent) {
                try {
                    ((Disposable.Parent) disposable).beforeTreeDispose();
                } catch (Throwable throwable) {
                    if (exceptions == null) {
                        exceptions = new SmartList<>();
                    }
                    exceptions.add(throwable);
                }
            }
        }

        for (Disposable disposable : toDispose) {
            try {
                disposable.dispose();
            } catch (Throwable throwable) {
                if (exceptions == null) {
                    exceptions = new SmartList<>();
                }
                exceptions.add(throwable);
            }
        }

        if (exceptions != null) {
            handleExceptions(exceptions);
        }
    }

    Throwable getDisposalTrace(Disposable object) {
        synchronized (getTreeLock()) {
            Throwable trace = disposedObjects.get(object);
            return trace == UNKNOWN_TRACE ? null : trace;
        }
    }

    boolean isDisposed(Disposable object) {
        if (object instanceof CheckedDisposable) {
            return ((CheckedDisposable) object).isDisposed();
        }
        synchronized (getTreeLock()) {
            return disposedObjects.get(object) != null;
        }
    }

    private void checkWasNotAddedAlreadyAsChild(
            ObjectNode childNode,
            ObjectNode parentNode
    ) {
        for (
                ObjectNode node = childNode;
                node != rootNode && node != null;
                node = objectToParentNode.get(node.getObject())
        ) {
            if (node == parentNode) {
                throw new IncorrectOperationException(
                        "'" + childNode.getObject()
                                + "' was already added as a child of '"
                                + parentNode.getObject() + "'"
                );
            }
        }
    }

    private void runWithTrace(
            BiFunction<ObjectTree, Throwable, List<Disposable>> action
    ) {
        Throwable trace = TOPMOST_DISPOSE_TRACE.get();
        boolean needTrace = Disposer.isDebugMode() && trace == null;

        if (needTrace) {
            trace = new Throwable();
            TOPMOST_DISPOSE_TRACE.set(trace);
        }

        List<Disposable> disposables;
        synchronized (getTreeLock()) {
            disposables = action.apply(this, trace);
        }

        try {
            disposeStrandedList(disposables);
        } finally {
            if (needTrace) {
                TOPMOST_DISPOSE_TRACE.remove();
            }
        }
    }

    void executeAllChildren(
            Disposable object,
            Predicate<? super Disposable> predicate
    ) {
        runWithTrace((tree, trace) -> {
            ObjectNode parentNode = getParentNode(object);
            ObjectNode node = parentNode.findChildNode(object);
            if (node == null) {
                return Collections.emptyList();
            }

            List<Disposable> disposables = new ArrayList<>();
            node.removeChildNodesRecursively(
                    disposables, tree, trace, predicate
            );
            for (Disposable disposable : disposables) {
                objectToParentNode.remove(disposable);
            }
            markCheckedDisposed(disposables);
            return disposables;
        });
    }

    void executeAll(Disposable object, boolean processUnregistered) {
        runWithTrace((tree, trace) -> {
            ObjectNode parentNode = getParentNode(object);
            ObjectNode node = parentNode.findChildNode(object);
            if (node == null && !processUnregistered) {
                return Collections.emptyList();
            }

            List<Disposable> disposables = new ArrayList<>();
            if (node != null) {
                node.removeChildNodesRecursively(
                        disposables, tree, trace, null
                );
                parentNode.removeChildNode(node);
            }

            if (rememberDisposedTrace(object, trace) == null) {
                disposables.add(object);
            }

            for (Disposable disposable : disposables) {
                objectToParentNode.remove(disposable);
            }
            markCheckedDisposed(disposables);
            return disposables;
        });
    }

    private Object getTreeLock() {
        return rootNode;
    }

    private static void handleExceptions(List<? extends Throwable> exceptions) {
        for (Throwable exception : exceptions) {
            Log.e(
                    TAG,
                    "Exception thrown from Disposable.dispose()",
                    exception
            );
        }
    }

    public void assertNoReferenceKeptInTree(Disposable disposable) {
        synchronized (getTreeLock()) {
            rootNode.assertNoReferencesKept(disposable);
        }
    }

    public void assertNoReferenceKeptInTree(
            Class<Disposable> disposableClass
    ) {
        synchronized (getTreeLock()) {
            rootNode.assertNoReferencesKept(disposableClass);
        }
    }

    public void assertNoReferenceKeptInTree(Predicate<Object> predicate) {
        synchronized (getTreeLock()) {
            rootNode.assertNoReferencesKept(predicate);
        }
    }

    public String printParentChainToRoot(Disposable disposable) {
        List<Disposable> chain = getParentChainToRoot(disposable);
        if (chain == null) {
            return null;
        }

        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < chain.size(); i++) {
            Disposable parent = chain.get(i);
            builder.append(i == 0 ? "  " : "\n    <- ")
                    .append(parent)
                    .append(" (")
                    .append(parent.getClass().getName())
                    .append(')');
        }
        builder.append("\n    <- ROOT");
        return builder.toString();
    }

    public List<Disposable> getParentChainToRoot(Disposable disposable) {
        synchronized (getTreeLock()) {
            ObjectNode parentNode = objectToParentNode.get(disposable);
            if (parentNode == null
                    && rootNode.findChildNode(disposable) == null) {
                return null;
            }

            List<Disposable> chain = new ArrayList<>();
            chain.add(disposable);
            for (
                    ObjectNode current = parentNode;
                    current != null && current != rootNode;
                    current = objectToParentNode.get(current.getObject())
            ) {
                chain.add(current.getObject());
            }
            return chain;
        }
    }

    void assertIsEmpty(boolean throwError) {
        synchronized (getTreeLock()) {
            rootNode.assertNoChildren(throwError);
        }
    }

    Throwable getRegistrationTrace(Disposable object) {
        synchronized (getTreeLock()) {
            ObjectNode objectNode =
                    getParentNode(object).findChildNode(object);
            return objectNode == null ? null : objectNode.getTrace();
        }
    }

    Throwable rememberDisposedTrace(Disposable object, Throwable trace) {
        if (object instanceof CheckedDisposable) {
            return null;
        }
        return disposedObjects.put(
                object,
                trace != null ? trace : UNKNOWN_TRACE
        );
    }

    void clearDisposedObjectTraces() {
        synchronized (getTreeLock()) {
            disposedObjects.clear();
            for (ObjectNode node : objectToParentNode.values()) {
                node.clearTrace();
            }
        }
    }

    private static final class WeakIdentityMap<K, V> {

        private final ReferenceQueue<K> queue = new ReferenceQueue<>();
        private final Map<IdentityWeakReference<K>, V> values =
                new java.util.HashMap<>();

        V get(K key) {
            expungeStaleEntries();
            return values.get(new IdentityWeakReference<>(key));
        }

        V put(K key, V value) {
            expungeStaleEntries();
            return values.put(new IdentityWeakReference<>(key, queue), value);
        }

        V remove(K key) {
            expungeStaleEntries();
            return values.remove(new IdentityWeakReference<>(key));
        }

        void clear() {
            values.clear();
            while (queue.poll() != null) {
            }
        }

        @SuppressWarnings("unchecked")
        private void expungeStaleEntries() {
            IdentityWeakReference<K> reference;
            while ((reference =
                    (IdentityWeakReference<K>) queue.poll()) != null) {
                values.remove(reference);
            }
        }
    }

    private static final class IdentityWeakReference<T>
            extends WeakReference<T> {

        private final int hash;

        IdentityWeakReference(T referent) {
            super(referent);
            hash = System.identityHashCode(referent);
        }

        IdentityWeakReference(T referent, ReferenceQueue<T> queue) {
            super(referent, queue);
            hash = System.identityHashCode(referent);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof IdentityWeakReference)) {
                return false;
            }
            Object left = get();
            Object right = ((IdentityWeakReference<?>) other).get();
            return left != null && left == right;
        }
    }
}
