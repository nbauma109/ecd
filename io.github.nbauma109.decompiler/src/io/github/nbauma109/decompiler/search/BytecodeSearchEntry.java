/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.search;

import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.builder.EqualsBuilder;
import org.apache.commons.lang3.builder.HashCodeBuilder;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.JavaCore;

public class BytecodeSearchEntry {

    public enum Kind {
        TYPE,
        METHOD,
        CONSTRUCTOR,
        FIELD,
        PACKAGE,
        MODULE
    }

    public enum Access {
        NONE,
        READ,
        WRITE,
        READ_WRITE
    }

    public enum TypeCategory {
        UNKNOWN,
        CLASS,
        INTERFACE,
        ENUM,
        ANNOTATION
    }

    private final Kind kind;
    private final boolean declaration;
    private final String elementHandle;
    private final IJavaElement anonymousElementFallback;
    private final String name;
    private final String qualifiedName;
    private final String declaringTypeName;
    private final String descriptor;
    private final Access access;
    private final TypeCategory typeCategory;
    private final int occurrenceCount;

    public BytecodeSearchEntry(Kind kind, boolean declaration, ElementReference elementReference,
            SymbolReference symbolReference) {
        this(kind, declaration, elementReference, symbolReference, Access.NONE);
    }

    public BytecodeSearchEntry(Kind kind, boolean declaration, ElementReference elementReference,
            SymbolReference symbolReference, Access access) {
        this(kind, declaration, elementReference, symbolReference, access, TypeCategory.UNKNOWN);
    }

    public BytecodeSearchEntry(Kind kind, boolean declaration, ElementReference elementReference,
            SymbolReference symbolReference, Access access, TypeCategory typeCategory) {
        this(kind, declaration, elementReference, symbolReference, access, typeCategory, 1);
    }

    public BytecodeSearchEntry(Kind kind, boolean declaration, ElementReference elementReference,
            SymbolReference symbolReference, Access access, TypeCategory typeCategory, int occurrenceCount) {
        this.kind = kind;
        this.declaration = declaration;
        this.elementHandle = elementReference.handle();
        this.anonymousElementFallback = elementReference.anonymousFallback();
        this.name = symbolReference.name() == null ? "" : symbolReference.name(); //$NON-NLS-1$
        this.qualifiedName = symbolReference.qualifiedName() == null ? this.name : symbolReference.qualifiedName();
        this.declaringTypeName = symbolReference.declaringTypeName();
        this.descriptor = symbolReference.descriptor();
        this.access = access == null ? Access.NONE : access;
        this.typeCategory = typeCategory == null ? TypeCategory.UNKNOWN : typeCategory;
        this.occurrenceCount = occurrenceCount < 1 ? 1 : occurrenceCount;
    }

    public BytecodeSearchEntry(Kind kind, boolean declaration, IJavaElement element, String name, String qualifiedName,
            String declaringTypeName, String descriptor) {
        this(kind, declaration, elementReference(element),
                new SymbolReference(name, qualifiedName, declaringTypeName, descriptor));
    }

    public static ElementReference elementReference(String handle, IJavaElement anonymousFallback) {
        return new ElementReference(handle, anonymousFallback);
    }

    public static SymbolReference symbolReference(String name, String qualifiedName, String declaringTypeName,
            String descriptor) {
        return new SymbolReference(name, qualifiedName, declaringTypeName, descriptor);
    }

    private static ElementReference elementReference(IJavaElement element) {
        if (element == null) {
            return new ElementReference(null, null);
        }
        String handle = element.getHandleIdentifier();
        return new ElementReference(handle, anonymousElementFallback(handle, element));
    }

    private static IJavaElement anonymousElementFallback(String elementHandle, IJavaElement element) {
        return Strings.CS.contains(elementHandle, "[~") ? element : null; //$NON-NLS-1$
    }

    public record ElementReference(String handle, IJavaElement anonymousFallback) {
    }

    public record SymbolReference(String name, String qualifiedName, String declaringTypeName, String descriptor) {
    }

    Kind getKind() {
        return kind;
    }

    public boolean isDeclaration() {
        return declaration;
    }

    public IJavaElement getElement() {
        IJavaElement element = elementHandle == null ? null : JavaCore.create(elementHandle);
        return element == null ? anonymousElementFallback : element;
    }

    public String getElementHandle() {
        return elementHandle;
    }

    public IJavaElement getAnonymousElementFallback() {
        return anonymousElementFallback;
    }

    public String getName() {
        return name;
    }

    public String getQualifiedName() {
        return qualifiedName;
    }

    String getDeclaringTypeName() {
        return declaringTypeName;
    }

    public String getDescriptor() {
        return descriptor;
    }

    public Access getAccess() {
        return access;
    }

    public TypeCategory getTypeCategory() {
        return typeCategory;
    }

    public int getOccurrenceCount() {
        return occurrenceCount;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null || getClass() != obj.getClass()) {
            return false;
        }
        BytecodeSearchEntry other = (BytecodeSearchEntry) obj;
        return new EqualsBuilder()
                .append(kind, other.kind)
                .append(declaration, other.declaration)
                .append(elementHandle, other.elementHandle)
                .append(name, other.name)
                .append(qualifiedName, other.qualifiedName)
                .append(declaringTypeName, other.declaringTypeName)
                .append(descriptor, other.descriptor)
                .append(access, other.access)
                .append(typeCategory, other.typeCategory)
                .isEquals();
    }

    @Override
    public int hashCode() {
        return new HashCodeBuilder()
                .append(kind)
                .append(declaration)
                .append(elementHandle)
                .append(name)
                .append(qualifiedName)
                .append(declaringTypeName)
                .append(descriptor)
                .append(access)
                .append(typeCategory)
                .toHashCode();
    }

}
