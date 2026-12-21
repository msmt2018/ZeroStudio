package com.intellij.openapi.util;

import android.util.Log;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.objectTree.ThrowableInterner;
import com.intellij.util.SmartList;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class ObjectNode {

    public static final int REASONABLY_BIG = 500;

    private static final String TAG = "ZeroStudio.Disposer";

    private final Disposable object;
    private NodeChildren children = EMPTY;
    private Throwable trace;

    private ObjectNode(Disposable object, boolean parentIsRoot) {
        this.object = object;
        this.trace = parentIsRoot && Disposer.isDebugMode()
                ? ThrowableInterner.intern(new Throwable())
                : null;
    }

    private ObjectNode() {
        this.object = ROOT_DISPOSABLE;
    }

    private static final Disposable ROOT_DISPOSABLE =
            new RootDisposable();

    private static final class RootDisposable implements Disposable {
        @Override
        public void dispose() {
        }

        @Override
        public String toString() {
            return "ROOT_DISPOSABLE";
        }
    }

    void assertNoChildren(boolean throwError) {
        for (ObjectNode childNode : children.getAllNodes()) {
            Disposable child = childNode.getObject();
            RuntimeException exception = new RuntimeException(
                    "Memory leak detected: '" + child + "' ("
                            + child.getClass() + ") was registered in Disposer"
                            + " as a child of '" + getObject() + "' ("
                            + getObject().getClass() + ")."
                            + "\nRegister it with a proper parent disposable"
                            + " or dispose it directly."
                            + "\nRegistration trace is attached as the cause.",
                    childNode.getTrace()
            );

            if (throwError) {
                throw exception;
            }

            Log.e(TAG, exception.getMessage(), exception);
        }
    }

    private boolean isRootNode() {
        return object == ROOT_DISPOSABLE;
    }

    static ObjectNode createRootNode() {
        return new ObjectNode();
    }

    private void addChildNode(ObjectNode childNode) {
        NodeChildren current = children;
        NodeChildren updated = current.addChildNode(childNode);
        if (current != updated) {
            children = updated;
        }
    }

    void removeChildNode(ObjectNode childNode) {
        children.removeChildNode(childNode.getObject());
    }

    ObjectNode moveChildNodeToOtherParent(
            Disposable child,
            ObjectNode otherParentNode
    ) {
        ObjectNode childNode = children.removeChildNode(child);
        if (childNode == null) {
            childNode = new ObjectNode(child, isRootNode());
        }

        otherParentNode.addChildNode(childNode);

        if (childNode.getObject() != child) {
            throw new IllegalStateException(
                    "Disposable identity invariant violated"
            );
        }

        return childNode;
    }

    void removeChildNodesRecursively(
            List<? super Disposable> result,
            ObjectTree tree,
            Throwable disposalTrace,
            Predicate<? super Disposable> predicate
    ) {
        children.removeChildrenIf(predicate, childNode -> {
            childNode.removeChildNodesRecursively(
                    result,
                    tree,
                    disposalTrace,
                    null
            );

            Disposable child = childNode.getObject();
            boolean alreadyDisposed =
                    tree.rememberDisposedTrace(child, disposalTrace) != null;

            if (!alreadyDisposed) {
                result.add(child);
            }
        });
    }

    Disposable getObject() {
        return object;
    }

    @Override
    public String toString() {
        return isRootNode() ? "ROOT" : "Node: " + object;
    }

    Throwable getTrace() {
        return trace;
    }

    void clearTrace() {
        trace = null;
    }

    void assertNoReferencesKept(Disposable disposable) {
        if (getObject() == disposable) {
            throw new AssertionError(
                    "Disposable reference is still reachable from the tree"
            );
        }

        for (ObjectNode node : children.getAllNodes()) {
            node.assertNoReferencesKept(disposable);
        }
    }

    void assertNoReferencesKept(Class<Disposable> disposableClass) {
        if (getObject().getClass() == disposableClass) {
            throw new AssertionError(
                    "Disposable class reference is still reachable: "
                            + disposableClass.getName()
            );
        }

        for (ObjectNode node : children.getAllNodes()) {
            node.assertNoReferencesKept(disposableClass);
        }
    }

    void assertNoReferencesKept(Predicate<Object> predicate) {
        if (predicate.test(getObject())) {
            throw new AssertionError(
                    "Forbidden object is still reachable from the tree: "
                            + getObject()
            );
        }

        for (ObjectNode node : children.getAllNodes()) {
            node.assertNoReferencesKept(predicate);
        }
    }

    ObjectNode findChildNode(Disposable child) {
        return children.findChildNode(child);
    }

    ObjectNode findOrCreateChildNode(Disposable child) {
        ObjectNode existing = findChildNode(child);
        if (existing != null) {
            return existing;
        }

        ObjectNode created = new ObjectNode(child, isRootNode());
        addChildNode(created);
        return created;
    }

    void clean() {
        children = EMPTY;
    }

    private static final class MapNodeChildren implements NodeChildren {

        private final IdentityHashMap<Disposable, ObjectNode> index =
                new IdentityHashMap<>();
        private final List<ObjectNode> orderedNodes = new ArrayList<>();

        MapNodeChildren(List<ObjectNode> initialNodes) {
            for (ObjectNode node : initialNodes) {
                index.put(node.getObject(), node);
                orderedNodes.add(node);
            }
        }

        @Override
        public ObjectNode removeChildNode(Disposable child) {
            ObjectNode removed = index.remove(child);
            if (removed == null) {
                return null;
            }

            for (int i = 0; i < orderedNodes.size(); i++) {
                if (orderedNodes.get(i).getObject() == child) {
                    orderedNodes.remove(i);
                    break;
                }
            }
            return removed;
        }

        @Override
        public ObjectNode findChildNode(Disposable child) {
            return index.get(child);
        }

        @Override
        public NodeChildren addChildNode(ObjectNode node) {
            Disposable child = node.getObject();
            ObjectNode previous = index.put(child, node);

            if (previous == null) {
                orderedNodes.add(node);
            } else {
                for (int i = 0; i < orderedNodes.size(); i++) {
                    if (orderedNodes.get(i).getObject() == child) {
                        orderedNodes.set(i, node);
                        break;
                    }
                }
            }
            return this;
        }

        @Override
        public void removeChildrenIf(
                Predicate<? super Disposable> condition,
                Consumer<? super ObjectNode> deletedNodeConsumer
        ) {
            for (int i = orderedNodes.size() - 1; i >= 0; i--) {
                ObjectNode childNode = orderedNodes.get(i);
                Disposable child = childNode.getObject();

                if (condition == null || condition.test(child)) {
                    orderedNodes.remove(i);
                    index.remove(child);
                    deletedNodeConsumer.accept(childNode);
                }
            }
        }

        @Override
        public Collection<ObjectNode> getAllNodes() {
            return orderedNodes;
        }
    }

    private static final class ListNodeChildren implements NodeChildren {

        private final List<ObjectNode> nodes;

        ListNodeChildren(ObjectNode firstNode) {
            nodes = new SmartList<>(firstNode);
        }

        @Override
        public ObjectNode removeChildNode(Disposable child) {
            for (int i = nodes.size() - 1; i >= 0; i--) {
                ObjectNode node = nodes.get(i);
                if (node.getObject() == child) {
                    return nodes.remove(i);
                }
            }
            return null;
        }

        @Override
        public ObjectNode findChildNode(Disposable child) {
            for (ObjectNode node : nodes) {
                if (node.getObject() == child) {
                    return node;
                }
            }
            return null;
        }

        @Override
        public NodeChildren addChildNode(ObjectNode node) {
            nodes.add(node);
            return nodes.size() > REASONABLY_BIG
                    ? new MapNodeChildren(nodes)
                    : this;
        }

        @Override
        public void removeChildrenIf(
                Predicate<? super Disposable> condition,
                Consumer<? super ObjectNode> deletedNodeConsumer
        ) {
            for (int i = nodes.size() - 1; i >= 0; i--) {
                ObjectNode childNode = nodes.get(i);
                Disposable child = childNode.getObject();

                if (condition == null || condition.test(child)) {
                    nodes.remove(i);
                    deletedNodeConsumer.accept(childNode);
                }
            }
        }

        @Override
        public Collection<ObjectNode> getAllNodes() {
            return nodes;
        }
    }

    private interface NodeChildren {
        ObjectNode removeChildNode(Disposable child);
        ObjectNode findChildNode(Disposable child);
        NodeChildren addChildNode(ObjectNode node);
        void removeChildrenIf(
                Predicate<? super Disposable> condition,
                Consumer<? super ObjectNode> deletedNodeConsumer
        );
        Collection<ObjectNode> getAllNodes();
    }

    private static final NodeChildren EMPTY = new NodeChildren() {
        @Override
        public ObjectNode removeChildNode(Disposable child) {
            return null;
        }

        @Override
        public ObjectNode findChildNode(Disposable child) {
            return null;
        }

        @Override
        public NodeChildren addChildNode(ObjectNode node) {
            return new ListNodeChildren(node);
        }

        @Override
        public void removeChildrenIf(
                Predicate<? super Disposable> condition,
                Consumer<? super ObjectNode> deletedNodeConsumer
        ) {
        }

        @Override
        public Collection<ObjectNode> getAllNodes() {
            return Collections.emptyList();
        }
    };
}
