package com.intellij.openapi.util;

import com.intellij.openapi.Disposable;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DisposerTest {

    @Test
    public void disposesChildrenBeforeParentInRegistrationTree() {
        List<String> order = new ArrayList<>();
        Disposable parent = recordingDisposable("parent", order);
        Disposable child = recordingDisposable("child", order);
        Disposable grandchild = recordingDisposable("grandchild", order);

        Disposer.register(parent, child);
        Disposer.register(child, grandchild);

        Disposer.dispose(parent);

        assertEquals(
                Arrays.asList("grandchild", "child", "parent"),
                order
        );
    }

    @Test
    public void registeringChildAgainMovesItToNewParent() {
        List<String> order = new ArrayList<>();
        Disposable firstParent = recordingDisposable("first", order);
        Disposable secondParent = recordingDisposable("second", order);
        Disposable child = recordingDisposable("child", order);

        Disposer.register(firstParent, child);
        Disposer.register(secondParent, child);

        Disposer.dispose(firstParent);
        assertEquals(Arrays.asList("first"), order);

        Disposer.dispose(secondParent);
        assertEquals(Arrays.asList("first", "child", "second"), order);
    }

    @Test
    public void checkedDisposableTracksDisposeAndCanBeRegisteredAgain() {
        Disposable parent = Disposer.newDisposable();
        CheckedDisposable child = Disposer.newCheckedDisposable();

        assertFalse(child.isDisposed());

        Disposer.register(parent, child);
        Disposer.dispose(parent);

        assertTrue(child.isDisposed());

        Disposable nextParent = Disposer.newDisposable();
        assertTrue(Disposer.tryRegister(nextParent, child));
        assertFalse(child.isDisposed());

        Disposer.dispose(nextParent);
        assertTrue(child.isDisposed());
    }

    @Test
    public void disposeChildrenLeavesParentAlive() {
        List<String> order = new ArrayList<>();
        Disposable parent = recordingDisposable("parent", order);
        Disposable first = recordingDisposable("first", order);
        Disposable second = recordingDisposable("second", order);

        Disposer.register(parent, first);
        Disposer.register(parent, second);

        Disposer.disposeChildren(parent, disposable -> disposable == first);

        assertEquals(Arrays.asList("first"), order);
        assertFalse(Disposer.isDisposed(parent));

        Disposer.dispose(parent);
        assertEquals(Arrays.asList("first", "second", "parent"), order);
    }

    private static Disposable recordingDisposable(
            String name,
            List<String> order
    ) {
        return new Disposable() {
            @Override
            public void dispose() {
                order.add(name);
            }

            @Override
            public String toString() {
                return name;
            }
        };
    }
}
