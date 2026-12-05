/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.actions;

import java.util.List;

import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.core.IField;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IMember;
import org.eclipse.jdt.core.IMethod;
import org.eclipse.jdt.core.ITypeRoot;
import org.eclipse.jdt.core.JavaModelException;
import org.eclipse.jdt.internal.ui.javaeditor.JavaEditor;
import org.eclipse.jdt.ui.JavaUI;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.ITextSelection;

import io.github.nbauma109.decompiler.search.BytecodeMemberLookup;
import io.github.nbauma109.decompiler.search.BytecodeMemberLookup.MemberRef;
import io.github.nbauma109.decompiler.util.DecompileUtil;
import io.github.nbauma109.decompiler.util.Logger;

/** What is selected in a decompiled class file: the elements JDT resolves, or else what the bytecode tells. */
@SuppressWarnings("restriction")
record EditorSelection(ITypeRoot typeRoot, String source, ITextSelection selection, List<IJavaElement> elements) {

    static EditorSelection of(JavaEditor editor, ITextSelection selection) {
        ITypeRoot typeRoot = JavaUI.getEditorInputTypeRoot(editor.getEditorInput());
        IDocument document = editor.getDocumentProvider() == null ? null
                : editor.getDocumentProvider().getDocument(editor.getEditorInput());
        IJavaElement[] elements = new IJavaElement[0];
        if (typeRoot != null && selection != null && selection.getOffset() >= 0) {
            try {
                // JDT loses the source ranges of a decompiled class file once other classes have been mapped, and then
                // resolves a declaration to its type and finds no enclosing method: map the displayed source again.
                if (typeRoot instanceof IClassFile classFile && document != null) {
                    DecompileUtil.updateSourceRanges(classFile, document.get());
                }
                elements = typeRoot.codeSelect(selection.getOffset(), selection.getLength());
            } catch (JavaModelException e) {
                Logger.debug(e);
            }
        }
        return new EditorSelection(typeRoot, document == null ? null : document.get(), selection, List.of(elements));
    }

    /** The bytecode references matching the selected name, only when JDT cannot resolve the selection. */
    List<MemberRef> unresolvedReferences() {
        if (!elements.isEmpty() || selection == null) {
            return List.of();
        }
        return BytecodeMemberLookup.find(typeRoot,
                BytecodeMemberLookup.identifierAt(source, selection.getOffset(), selection.getLength()));
    }

    /**
     * The fields and methods to show in the call hierarchy: those selected, or the enclosing method when the selection
     * names nothing. Empty when JDT's own behaviour applies, for instance when a type is selected.
     */
    IMember[] callHierarchyMembers() {
        if (!elements.isEmpty()) {
            boolean membersOnly = elements.stream()
                    .allMatch(element -> element instanceof IMethod || element instanceof IField);
            return membersOnly ? elements.toArray(IMember[]::new) : new IMember[0];
        }
        if (typeRoot == null || selection == null) {
            return new IMember[0];
        }
        List<MemberRef> references = unresolvedReferences();
        if (!references.isEmpty()) {
            return BytecodeMemberLookup.resolve(typeRoot.getJavaProject(), references);
        }
        try {
            return typeRoot.getElementAt(selection.getOffset()) instanceof IMethod method
                    ? new IMember[] { method } : new IMember[0];
        } catch (JavaModelException e) {
            Logger.debug(e);
            return new IMember[0];
        }
    }
}
