/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.schabi.newpipe.aksara;

import android.os.Bundle;
import android.os.Parcelable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.Serializable;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Puts the {@link State} fields of a screen in Android's own saved state, and takes them back. */
public final class SavedFields {
    private static final Map<Class<?>, List<Field>> FIELDS = new ConcurrentHashMap<>();

    private SavedFields() {
    }

    /** The annotated fields of a class and of those it extends, up to Android's own classes. */
    @NonNull
    public static List<Field> of(@NonNull final Class<?> type) {
        final List<Field> known = FIELDS.get(type);
        if (known != null) {
            return known;
        }
        final List<Field> found = new ArrayList<>();
        for (Class<?> owner = type; owner != null && !isPlatform(owner);
                owner = owner.getSuperclass()) {
            for (final Field field : owner.getDeclaredFields()) {
                if (field.isAnnotationPresent(State.class)) {
                    field.setAccessible(true);
                    found.add(field);
                }
            }
        }
        FIELDS.put(type, found);
        return found;
    }

    public static void save(@NonNull final Object target, @NonNull final Bundle state) {
        try {
            for (final Field field : of(target.getClass())) {
                final Object value = field.get(target);
                if (value instanceof Parcelable) {
                    state.putParcelable(key(field), (Parcelable) value);
                } else {
                    state.putSerializable(key(field), (Serializable) value);
                }
            }
        } catch (final IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("deprecation") // The typed getters need Android 13.
    public static void restore(@NonNull final Object target, @Nullable final Bundle state) {
        if (state == null) {
            return;
        }
        state.setClassLoader(target.getClass().getClassLoader());
        try {
            for (final Field field : of(target.getClass())) {
                if (state.containsKey(key(field))) {
                    field.set(target, state.get(key(field)));
                }
            }
        } catch (final IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The declaring class is part of the key: a screen and its parent may use one name. */
    private static String key(final Field field) {
        return field.getDeclaringClass().getName() + "." + field.getName();
    }

    private static boolean isPlatform(final Class<?> type) {
        final String name = type.getName();
        return name.startsWith("android.") || name.startsWith("androidx.")
                || name.startsWith("java.");
    }
}
