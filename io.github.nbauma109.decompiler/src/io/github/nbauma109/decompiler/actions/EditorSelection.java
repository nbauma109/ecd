/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.actions;

import java.util.List;
import java.util.Map;

import org.eclipse.jdt.core.IField;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IMember;
import org.eclipse.jdt.core.IMethod;
import org.eclipse.jdt.core.ITypeRoot;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.JavaModelException;
import org.eclipse.jdt.core.dom.AST;
import org.eclipse.jdt.core.dom.ASTNode;
import org.eclipse.jdt.core.dom.ASTParser;
import org.eclipse.jdt.core.dom.MethodDeclaration;
import org.eclipse.jdt.core.dom.NodeFinder;
import org.eclipse.jdt.internal.ui.javaeditor.JavaEditor;
import org.eclipse.jdt.ui.JavaUI;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.text.ITextSelection;

import io.github.nbauma109.decompiler.search.BytecodeMemberLookup;
import io.github.nbauma109.decompiler.search.BytecodeMemberLookup.MemberRef;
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
            return enclosingMethod();
        } catch (JavaModelException e) {
            Logger.debug(e);
            return new IMember[0];
        }
    }

    // ITypeRoot.getElementAt() depends on JDT source ranges, which a reopened decompiled class file no longer has: the
    // displayed text is parsed instead, and JDT only asked to resolve the name of the surrounding declaration.
    private IMember[] enclosingMethod() throws JavaModelException {
        if (source == null) {
            return new IMember[0];
        }
        ASTNode node = NodeFinder.perform(parse(source), selection.getOffset(), 0);
        while (node != null && !(node instanceof MethodDeclaration)) {
            node = node.getParent();
        }
        if (node instanceof MethodDeclaration declaration) {
            IJavaElement[] declared = typeRoot.codeSelect(declaration.getName().getStartPosition(), 0);
            if (declared.length == 1 && declared[0] instanceof IMethod method) {
                return new IMember[] { method };
            }
        }
        return new IMember[0];
    }

    private static ASTNode parse(String source) {
        ASTParser parser = ASTParser.newParser(AST.getJLSLatest());
        Map<String, String> options = JavaCore.getOptions();
        JavaCore.setComplianceOptions(JavaCore.latestSupportedJavaVersion(), options);
        parser.setCompilerOptions(options);
        parser.setSource(source.toCharArray());
        return parser.createAST(null);
    }
}
