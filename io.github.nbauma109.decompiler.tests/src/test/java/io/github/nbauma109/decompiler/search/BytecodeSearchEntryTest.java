/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import static io.github.nbauma109.decompiler.search.SearchTestAccess.createEntry;
import static io.github.nbauma109.decompiler.search.SearchTestAccess.read;

import java.lang.reflect.Proxy;

import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.ISourceReference;
import org.eclipse.jdt.core.SourceRange;
import org.junit.Test;

import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.Access;
import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.Kind;
import io.github.nbauma109.decompiler.search.BytecodeSearchEntry.TypeCategory;

@SuppressWarnings("restriction")
public class BytecodeSearchEntryTest {

    @Test
    public void normalizesMissingSymbolMetadataAndOccurrenceCount() {
        BytecodeSearchEntry entry = createEntry(Kind.TYPE, true, BytecodeSearchEntry.elementReference(null, null),
                BytecodeSearchEntry.symbolReference(null, null, null, null), null, null, 0);

        assertEquals("", entry.getName());
        assertEquals("", entry.getQualifiedName());
        assertEquals(Access.NONE, read(Access.class, entry, "getAccess"));
        assertEquals(TypeCategory.UNKNOWN, read(TypeCategory.class, entry, "getTypeCategory"));
        assertEquals(1, read(Integer.class, entry, "getOccurrenceCount").intValue());
        assertNull(read(IJavaElement.class, entry, "getElement"));
        assertNull(entry.getElementHandle());
    }

    @Test
    public void occurrenceCountDoesNotChangeSymbolIdentity() {
        BytecodeSearchEntry first = entry("call", true, null, 1);
        BytecodeSearchEntry repeated = entry("call", true, null, 8);

        assertEquals(first, repeated);
        assertEquals(repeated, first);
        assertEquals(first.hashCode(), repeated.hashCode());
        assertNotEquals(first, null);
        assertNotEquals(first, createEntry(Kind.FIELD, true, BytecodeSearchEntry.elementReference(null, null),
                BytecodeSearchEntry.symbolReference("call", null, null, null), Access.NONE, TypeCategory.UNKNOWN, 1));
        assertNotEquals(first, entry("other", true, null, 1));
        assertNotEquals(first, entry("call", false, null, 1));
        assertEquals(8, read(Integer.class, repeated, "getOccurrenceCount").intValue());
    }

    @Test
    public void constructorRetainsAnonymousElementButNotOrdinaryHandleFallback() {
        IJavaElement anonymous = element("=project[~anonymous", null, null);
        IJavaElement ordinary = element("=project", null, null);
        BytecodeSearchEntry anonymousEntry = new BytecodeSearchEntry(Kind.TYPE, true, anonymous,
                "Type", null, null, null);
        BytecodeSearchEntry ordinaryEntry = new BytecodeSearchEntry(Kind.TYPE, true, ordinary,
                "Type", null, null, null);

        assertSame(anonymous, read(IJavaElement.class, anonymousEntry, "getAnonymousElementFallback"));
        assertEquals("=project[~anonymous", anonymousEntry.getElementHandle());
        assertNull(read(IJavaElement.class, ordinaryEntry, "getAnonymousElementFallback"));
        assertEquals("=project", ordinaryEntry.getElementHandle());
        assertEquals("Type", ordinaryEntry.getQualifiedName());
    }

    @Test
    public void searchElementAdaptsToFallbackAndUsesItsName() {
        IJavaElement fallback = element(null, null, null);
        BytecodeSearchEntry entry = entry("call", false, fallback, 1);
        BytecodeSearchElement searchElement = new BytecodeSearchElement(entry);
        BytecodeSearchElement equal = new BytecodeSearchElement(entry("other", true, fallback, 1));

        assertSame(entry, read(BytecodeSearchEntry.class, searchElement, "getEntry"));
        assertSame(fallback, read(IJavaElement.class, searchElement, "getJavaElement"));
        assertSame(fallback, searchElement.getAdapter(IJavaElement.class));
        assertNull(searchElement.getAdapter(String.class));
        assertEquals("fixture", searchElement.toString());
        assertEquals(searchElement, equal);
        assertEquals(equal, searchElement);
        assertEquals(searchElement.hashCode(), equal.hashCode());
        assertNotEquals(searchElement, null);
        BytecodeSearchEntry differentEntry = createEntry(Kind.METHOD, false, BytecodeSearchEntry.elementReference("different", null),
                BytecodeSearchEntry.symbolReference("call", null, null, null),
                Access.NONE, TypeCategory.UNKNOWN, 1);
        assertNotEquals(searchElement, new BytecodeSearchElement(differentEntry));
    }

    @Test
    public void searchElementWithoutJavaElementUsesSymbolName() {
        BytecodeSearchElement element = new BytecodeSearchElement(entry("call", false, null, 1));
        assertEquals("call", element.toString());
        assertNull(element.getAdapter(IJavaElement.class));
    }

    @Test
    public void matchesForSameElementStartWithDistinctOffsets() {
        BytecodeSearchEntry entry = entry("call", false, null, 3);
        BytecodeSearchMatch first = new BytecodeSearchMatch(entry);
        BytecodeSearchMatch second = new BytecodeSearchMatch(entry, 2);

        assertSame(entry, first.getEntry());
        assertEquals(0, first.getOrdinal());
        assertEquals(2, second.getOrdinal());
        assertNotEquals(first.getOffset(), second.getOffset());
        assertEquals(first.getElement(), second.getElement());
        assertEquals(4, first.getLength());
        assertEquals(1, new BytecodeSearchMatch(entry("", false, null, 1)).getLength());
    }

    @Test
    public void declarationPrefersNameRangeAndReferenceUsesSourceRange() {
        IJavaElement fallback = element(null, new SourceRange(12, 2), new SourceRange(5, 20));
        BytecodeSearchMatch declaration = new BytecodeSearchMatch(entry("call", true, fallback, 1));
        BytecodeSearchMatch reference = new BytecodeSearchMatch(entry("call", false, fallback, 1));

        assertEquals(2, declaration.getLength());
        assertEquals(4, reference.getLength());
    }

    @Test
    public void invalidNameRangeFallsBackToSourceRange() {
        IJavaElement fallback = element(null, new SourceRange(-1, 2), new SourceRange(5, 3));
        assertEquals(3, new BytecodeSearchMatch(entry("call", true, fallback, 1)).getLength());

        IJavaElement unavailable = element(null, new SourceRange(0, 0), new SourceRange(-1, 0));
        assertEquals(4, new BytecodeSearchMatch(entry("call", true, unavailable, 1)).getLength());
    }

    private static BytecodeSearchEntry entry(String name, boolean declaration, IJavaElement fallback, int count) {
        return createEntry(Kind.METHOD, declaration, BytecodeSearchEntry.elementReference(null, fallback),
                BytecodeSearchEntry.symbolReference(name, null, null, null),
                Access.NONE, TypeCategory.UNKNOWN, count);
    }

    private static IJavaElement element(String handle, SourceRange nameRange, SourceRange sourceRange) {
        return IJavaElement.class.cast(Proxy.newProxyInstance(IJavaElement.class.getClassLoader(),
                new Class<?>[] { IJavaElement.class, ISourceReference.class }, (proxy, method, arguments) -> {
                    switch (method.getName()) {
                    case "getHandleIdentifier":
                        return handle;
                    case "getElementName":
                        return "fixture";
                    case "getNameRange":
                        return nameRange;
                    case "getSourceRange":
                        return sourceRange;
                    default:
                        throw new UnsupportedOperationException(method.getName());
                    }
                }));
    }
}
