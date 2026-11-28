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

import static io.github.nbauma109.decompiler.search.SearchTestAccess.createEntry;
import static io.github.nbauma109.decompiler.search.SearchTestAccess.invoke;
import static io.github.nbauma109.decompiler.search.SearchTestAccess.read;
import static io.github.nbauma109.decompiler.search.SearchTestAccess.searchClass;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.jdt.core.IJavaElement;
import org.junit.Test;

import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.Access;
import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.Kind;
import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.TypeCategory;

@SuppressWarnings("restriction")
public class HeapEntryStoreTest {

    @Test
    public void storesSymbolMetadataAndOccurrenceCounts() {
        BytecodeSearchEntry field = entry(Kind.FIELD, false, "value", "example.Type.value", Access.READ_WRITE);
        BytecodeSearchEntry method = entry(Kind.METHOD, true, "call", "example.Type.call", Access.NONE);
        BytecodeSearchEntry unnamed = new BytecodeSearchEntry(Kind.TYPE, true, null, null, null, null, null);

        try (EntryStore store = store(List.of(field, method, unnamed), new int[] { 7, 3, 1 })) {
            assertEquals(3, store.size());
            assertEquals(field, entryAt(store, 0));
            assertEquals(7, read(Integer.class, entryAt(store, 0), "getOccurrenceCount").intValue());
            assertEquals(method, entryAt(store, 1));
            assertEquals(3, read(Integer.class, entryAt(store, 1), "getOccurrenceCount").intValue());
            assertEquals(unnamed, entryAt(store, 2));
            assertEquals(1, read(Integer.class, entryAt(store, 2), "getOccurrenceCount").intValue());
            assertNull(entryAt(store, 2).getElementHandle());
            assertNull(read(String.class, entryAt(store, 2), "getDescriptor"));
        }
    }

    @Test
    public void collectsBySimpleNameOrDistinctQualifiedNameWithoutDuplicates() throws Exception {
        BytecodeSearchEntry first = entry(Kind.METHOD, true, "alpha", "example.Type.alpha", Access.NONE);
        BytecodeSearchEntry second = entry(Kind.METHOD, false, "beta", "example.Type.beta", Access.NONE);
        BytecodeSearchEntry third = entry(Kind.METHOD, false, "alpha", "example.Type.beta", Access.NONE);
        BytecodeSearchEntry field = entry(Kind.FIELD, false, "alpha", "example.Type.beta", Access.READ);

        try (EntryStore store = store(List.of(first, second, third, field),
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
        try (EntryStore store = store(List.of(), new int[0])) {
            assertEquals(0, store.size());
            assertTrue(collect(store, null, null, true).isEmpty());
        }
    }

    @Test
    public void dictionaryAssignsStableIdentifiersAndDoesNotStoreNull() {
        Object dictionary = SearchTestAccess.construct(searchClass("HeapEntryStore$Dictionary"));
        assertEquals(-1, dictionaryId(dictionary, null));
        assertEquals(0, dictionaryId(dictionary, "first"));
        assertEquals(1, dictionaryId(dictionary, "second"));
        assertEquals(0, dictionaryId(dictionary, "first"));
        assertArrayEquals(new String[] { "first", "second" }, read(String[].class, dictionary, "values"));
    }

    @Test
    public void elementDictionaryRetainsFirstAvailableAnonymousFallback() {
        IJavaElement first = javaElement();
        IJavaElement second = javaElement();
        Object dictionary = SearchTestAccess.construct(searchClass("HeapEntryStore$ElementDictionary"));

        assertEquals(-1, elementId(dictionary, null, first));
        assertEquals(0, elementId(dictionary, "handle", null));
        assertEquals(0, elementId(dictionary, "handle", first));
        assertEquals(0, elementId(dictionary, "handle", second));
        assertEquals(1, elementId(dictionary, "other", null));
        assertArrayEquals(new String[] { "handle", "other" }, read(String[].class, dictionary, "handles"));
        assertSame(first, read(IJavaElement[].class, dictionary, "fallbacks")[0]);
        assertNull(read(IJavaElement[].class, dictionary, "fallbacks")[1]);
    }

    @Test
    public void roundTripPreservesAnonymousFallbackForSharedHandle() {
        IJavaElement fallback = javaElement();
        BytecodeSearchEntry original = createEntry(Kind.TYPE, true, BytecodeSearchEntry.elementReference("anonymous", fallback),
                BytecodeSearchEntry.symbolReference("Type", "example.Type", null, null),
                Access.NONE, TypeCategory.CLASS, 1);
        try (EntryStore store = store(List.of(original), new int[] { 1 })) {
            assertSame(fallback, read(IJavaElement.class, entryAt(store, 0), "getAnonymousElementFallback"));
            assertEquals(original, entryAt(store, 0));
        }
    }

    private static BytecodeSearchEntry entry(Kind kind, boolean declaration, String name,
            String qualifiedName, Access access) {
        return createEntry(kind, declaration, BytecodeSearchEntry.elementReference("handle", null),
                BytecodeSearchEntry.symbolReference(name, qualifiedName, "example.Type", "I"),
                access, TypeCategory.CLASS, 1);
    }

    private static List<BytecodeSearchEntry> collect(EntryStore store, String name, String qualifiedName,
            boolean wildcard) throws Exception {
        List<BytecodeSearchEntry> matches = new ArrayList<>();
        store.collect(Kind.METHOD, name, qualifiedName, wildcard, matches::add);
        return matches;
    }

    private static EntryStore store(List<BytecodeSearchEntry> entries, int[] counts) {
        return invoke(EntryStore.class, searchClass("HeapEntryStore"), null, "from",
                new Class<?>[] { List.class, int[].class }, entries, counts);
    }

    private static BytecodeSearchEntry entryAt(EntryStore store, int index) {
        return invoke(BytecodeSearchEntry.class, store.getClass(), store, "entry",
                new Class<?>[] { int.class }, index);
    }

    private static int dictionaryId(Object dictionary, String value) {
        return invoke(Integer.class, dictionary.getClass(), dictionary, "id",
                new Class<?>[] { String.class }, value);
    }

    private static int elementId(Object dictionary, String handle, IJavaElement fallback) {
        return invoke(Integer.class, dictionary.getClass(), dictionary, "id",
                new Class<?>[] { String.class, IJavaElement.class }, handle, fallback);
    }

    private static IJavaElement javaElement() {
        return IJavaElement.class.cast(Proxy.newProxyInstance(IJavaElement.class.getClassLoader(),
                new Class<?>[] { IJavaElement.class }, (proxy, method, arguments) -> {
                    throw new UnsupportedOperationException(method.getName());
                }));
    }
}
