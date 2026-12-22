// Copyright 2000-2025 JetBrains s.r.o. and contributors. Use of this source code is governed by the Apache 2.0 license.
package com.intellij.openapi.extensions;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Stable handle for an application-level extension point.
 *
 * <p>The Android implementation keeps extension instances in a process-local,
 * thread-safe registry. Registration handles are intended to be owned by the
 * registering component and disposed through the normal Disposable lifecycle.</p>
 */
public final class ExtensionPointName<T> {
    private static final ConcurrentHashMap<String, CopyOnWriteArrayList<Object>> REGISTRY =
            new ConcurrentHashMap<>();

    private final String name;

    public ExtensionPointName(String name) {
        this.name = requireName(name);
    }

    public static <T> ExtensionPointName<T> create(String name) {
        return new ExtensionPointName<>(name);
    }

    public String getName() {
        return name;
    }

    @SuppressWarnings("unchecked")
    public List<T> getExtensionList() {
        CopyOnWriteArrayList<Object> entries = REGISTRY.get(name);
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        ArrayList<T> result = new ArrayList<>(entries.size());
        for (Object entry : entries) {
            result.add((T) entry);
        }
        return List.copyOf(result);
    }

    @SuppressWarnings("unchecked")
    public T[] getExtensions() {
        List<T> values = getExtensionList();
        if (values.isEmpty()) {
            return (T[]) new Object[0];
        }
        Object array = java.lang.reflect.Array.newInstance(
                values.get(0).getClass(), values.size());
        for (int i = 0; i < values.size(); i++) {
            java.lang.reflect.Array.set(array, i, values.get(i));
        }
        return (T[]) array;
    }

    public List<T> getExtensionsIfPointIsRegistered() {
        return getExtensionList();
    }

    public boolean hasAnyExtensions() {
        CopyOnWriteArrayList<Object> entries = REGISTRY.get(name);
        return entries != null && !entries.isEmpty();
    }

    public T findFirstSafe(Predicate<? super T> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        for (T extension : getExtensionList()) {
            try {
                if (predicate.test(extension)) {
                    return extension;
                }
            } catch (RuntimeException ignored) {
                // A faulty extension must not prevent discovery of later extensions.
            }
        }
        return null;
    }

    public <R> R computeSafeIfAny(Function<? super T, ? extends R> processor) {
        Objects.requireNonNull(processor, "processor");
        for (T extension : getExtensionList()) {
            try {
                R value = processor.apply(extension);
                if (value != null) {
                    return value;
                }
            } catch (RuntimeException ignored) {
                // Continue with the remaining extensions.
            }
        }
        return null;
    }

    public void forEachExtensionSafe(Consumer<? super T> consumer) {
        Objects.requireNonNull(consumer, "consumer");
        for (T extension : getExtensionList()) {
            try {
                consumer.accept(extension);
            } catch (RuntimeException ignored) {
                // Isolate failures between extension instances.
            }
        }
    }

    public <V extends T> V findExtension(Class<V> implementationClass) {
        Objects.requireNonNull(implementationClass, "implementationClass");
        for (T extension : getExtensionList()) {
            if (implementationClass.isInstance(extension)) {
                return implementationClass.cast(extension);
            }
        }
        return null;
    }

    public <V extends T> V findExtensionOrFail(Class<V> implementationClass) {
        V extension = findExtension(implementationClass);
        if (extension == null) {
            throw new IllegalStateException(
                    "No extension of type " + implementationClass.getName()
                            + " registered at " + name);
        }
        return extension;
    }

    public <V extends T> V findFirstAssignableExtension(Class<V> implementationClass) {
        return findExtension(implementationClass);
    }

    /**
     * Registers an extension instance and returns an idempotent unregistration handle.
     * This method is the Android runtime registration entry point.
     */
    public com.intellij.openapi.Disposable registerExtension(T extension) {
        Objects.requireNonNull(extension, "extension");
        CopyOnWriteArrayList<Object> entries =
                REGISTRY.computeIfAbsent(name, ignored -> new CopyOnWriteArrayList<>());
        entries.addIfAbsent(extension);
        return new com.intellij.openapi.Disposable() {
            private volatile boolean disposed;

            @Override
            public void dispose() {
                if (!disposed) {
                    synchronized (this) {
                        if (!disposed) {
                            entries.remove(extension);
                            if (entries.isEmpty()) {
                                REGISTRY.remove(name, entries);
                            }
                            disposed = true;
                        }
                    }
                }
            }
        };
    }

    @Override
    public String toString() {
        return name;
    }

    private static String requireName(String value) {
        Objects.requireNonNull(value, "name");
        if (value.isBlank()) {
            throw new IllegalArgumentException("Extension point name must not be blank");
        }
        return value;
    }
}
