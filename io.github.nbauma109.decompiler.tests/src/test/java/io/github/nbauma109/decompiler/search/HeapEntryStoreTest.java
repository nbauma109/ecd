/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.search;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.jdt.core.IJavaElement;
import org.junit.Test;

import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.Access;
import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.Kind;
import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.TypeCategory;
import io.github.nbauma109.decompiler.search.HeapEntryStore.Dictionary;
import io.github.nbauma109.decompiler.search.HeapEntryStore.ElementDictionary;

@SuppressWarnings("restriction")
public class HeapEntryStoreTest {

    @Test
    public void storesSymbolMetadataAndOccurrenceCounts() {
        BytecodeSearchEntry field = entry(Kind.FIELD, false, "value", "example.Type.value", Access.READ_WRITE);
        BytecodeSearchEntry method = entry(Kind.METHOD, true, "call", "example.Type.call", Access.NONE);
        BytecodeSearchEntry unnamed = new BytecodeSearchEntry(Kind.TYPE, true, null, null, null, null, null);

        try (HeapEntryStore store = HeapEntryStore.from(List.of(field, method, unnamed), new int[] { 7, 3, 1 })) {
            assertEquals(3, store.size());
            assertEquals(field, store.entry(0));
            assertEquals(7, store.entry(0).getOccurrenceCount());
            assertEquals(method, store.entry(1));
            assertEquals(3, store.entry(1).getOccurrenceCount());
            assertEquals(unnamed, store.entry(2));
            assertEquals(1, store.entry(2).getOccurrenceCount());
            assertNull(store.entry(2).getElementHandle());
            assertNull(store.entry(2).getDescriptor());
        }
    }

    @Test
    public void collectsBySimpleNameOrDistinctQualifiedNameWithoutDuplicates() throws Exception {
        BytecodeSearchEntry first = entry(Kind.METHOD, true, "alpha", "example.Type.alpha", Access.NONE);
        BytecodeSearchEntry second = entry(Kind.METHOD, false, "beta", "example.Type.beta", Access.NONE);
        BytecodeSearchEntry third = entry(Kind.METHOD, false, "alpha", "example.Type.beta", Access.NONE);
        BytecodeSearchEntry field = entry(Kind.FIELD, false, "alpha", "example.Type.beta", Access.READ);

        try (HeapEntryStore store = HeapEntryStore.from(List.of(first, second, third, field),
                new int[] { 1, 1, 1, 1 })) {
            assertEquals(List.of(first, second, third), collect(store, "alpha", "example.Type.beta", false));
            assertEquals(List.of(second, third), collect(store, null, "example.Type.beta", false));
            assertEquals(List.of(first, third), collect(store, "alpha", "alpha", false));
            assertEquals(List.of(first, third), collect(store, "alpha", null, false));
            assertTrue(collect(store, null, null, false).isEmpty());
            assertTrue(collect(store, "missing", "missing", false).isEmpty());
            assertEquals(List.of(first, second, third), collect(store, null, null, true));
        }
    }

    @Test
    public void emptyStoreNeverEmitsEntries() throws Exception {
        try (HeapEntryStore store = HeapEntryStore.from(List.of(), new int[0])) {
            assertEquals(0, store.size());
            assertTrue(collect(store, null, null, true).isEmpty());
        }
    }

    @Test
    public void dictionaryAssignsStableIdentifiersAndDoesNotStoreNull() {
        Dictionary dictionary = new Dictionary();
        assertEquals(HeapEntryStore.NULL_ID, dictionary.id(null));
        assertEquals(0, dictionary.id("first"));
        assertEquals(1, dictionary.id("second"));
        assertEquals(0, dictionary.id("first"));
        assertArrayEquals(new String[] { "first", "second" }, dictionary.values());
    }

    @Test
    public void elementDictionaryRetainsFirstAvailableAnonymousFallback() {
        IJavaElement first = javaElement();
        IJavaElement second = javaElement();
        ElementDictionary dictionary = new ElementDictionary();

        assertEquals(HeapEntryStore.NULL_ID, dictionary.id(null, first));
        assertEquals(0, dictionary.id("handle", null));
        assertEquals(0, dictionary.id("handle", first));
        assertEquals(0, dictionary.id("handle", second));
        assertEquals(1, dictionary.id("other", null));
        assertArrayEquals(new String[] { "handle", "other" }, dictionary.handles());
        assertSame(first, dictionary.fallbacks()[0]);
        assertNull(dictionary.fallbacks()[1]);
    }

    @Test
    public void roundTripPreservesAnonymousFallbackForSharedHandle() {
        IJavaElement fallback = javaElement();
        BytecodeSearchEntry original = new BytecodeSearchEntry(Kind.TYPE, true,
                BytecodeSearchEntry.elementReference("anonymous", fallback),
                BytecodeSearchEntry.symbolReference("Type", "example.Type", null, null),
                Access.NONE, TypeCategory.CLASS);
        try (HeapEntryStore store = HeapEntryStore.from(List.of(original), new int[] { 1 })) {
            assertSame(fallback, store.entry(0).getAnonymousElementFallback());
            assertEquals(original, store.entry(0));
        }
    }

    private static BytecodeSearchEntry entry(Kind kind, boolean declaration, String name,
            String qualifiedName, Access access) {
        return new BytecodeSearchEntry(kind, declaration, BytecodeSearchEntry.elementReference("handle", null),
                BytecodeSearchEntry.symbolReference(name, qualifiedName, "example.Type", "I"),
                access, TypeCategory.CLASS);
    }

    private static List<BytecodeSearchEntry> collect(HeapEntryStore store, String name, String qualifiedName,
            boolean wildcard) throws Exception {
        List<BytecodeSearchEntry> matches = new ArrayList<>();
        store.collect(Kind.METHOD, name, qualifiedName, wildcard, matches::add);
        return matches;
    }

    private static IJavaElement javaElement() {
        return IJavaElement.class.cast(Proxy.newProxyInstance(IJavaElement.class.getClassLoader(),
                new Class<?>[] { IJavaElement.class }, (proxy, method, arguments) -> {
                    throw new UnsupportedOperationException(method.getName());
                }));
    }
}
