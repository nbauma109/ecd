/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.search;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.Access;
import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.Kind;
import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.TypeCategory;

@SuppressWarnings("restriction")
final class SearchTestAccess {

    private SearchTestAccess() {
    }

    // We use the production bundle's class loader because identical package names
    // in different Equinox bundles do not grant package-private access.
    static Class<?> searchClass(String simpleName) {
        try {
            return Class.forName(BytecodeSearchEntry.class.getPackageName() + "." + simpleName, true,
                    BytecodeSearchEntry.class.getClassLoader());
        } catch (ClassNotFoundException exception) {
            throw new AssertionError(exception);
        }
    }

    static Object construct(Class<?> type) {
        return construct(type, new Class<?>[0]);
    }

    private static Object construct(Class<?> type, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Constructor<?> constructor = type.getDeclaredConstructor(parameterTypes);
            constructor.setAccessible(true);
            return constructor.newInstance(arguments);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    static <T> T invoke(Class<T> resultType, Class<?> owner, Object target, String name,
            Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = owner.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return resultType.cast(method.invoke(target, arguments));
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    static <T> T read(Class<T> resultType, Object target, String name) {
        return invoke(resultType, target.getClass(), target, name, new Class<?>[0]);
    }

    static BytecodeSearchEntry createEntry(Kind kind, boolean declaration, Object elementReference,
            Object symbolReference, Access access, TypeCategory typeCategory, int occurrenceCount) {
        return BytecodeSearchEntry.class.cast(construct(BytecodeSearchEntry.class,
                new Class<?>[] { Kind.class, boolean.class, elementReference.getClass(), symbolReference.getClass(),
                        Access.class, TypeCategory.class, int.class },
                kind, declaration, elementReference, symbolReference, access, typeCategory, occurrenceCount));
    }
}
