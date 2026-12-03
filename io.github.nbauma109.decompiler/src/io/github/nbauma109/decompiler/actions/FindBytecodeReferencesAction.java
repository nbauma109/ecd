/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.actions;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.jdt.core.IField;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IMethod;
import org.eclipse.jdt.core.search.IJavaSearchConstants;
import org.eclipse.jdt.internal.ui.javaeditor.JavaEditor;
import org.eclipse.jdt.internal.ui.search.JavaSearchQuery;
import org.eclipse.jdt.internal.ui.search.JavaSearchScopeFactory;
import org.eclipse.jdt.ui.actions.FindReferencesAction;
import org.eclipse.jdt.ui.search.QuerySpecification;
import org.eclipse.jface.text.ITextSelection;
import org.eclipse.search.ui.NewSearchUI;

import io.github.nbauma109.decompiler.search.BytecodeMemberLookup.MemberRef;
import io.github.nbauma109.decompiler.search.BytecodeSearchIndex;
import io.github.nbauma109.decompiler.search.MemberNameQuerySpecification;
import io.github.nbauma109.decompiler.search.MemberReferenceQuerySpecification;

/** References &gt; Workspace for decompiled code: fields and methods are also matched by name in the bytecode index. */
@SuppressWarnings("restriction")
public class FindBytecodeReferencesAction extends FindReferencesAction {

    private final JavaEditor editor;

    public FindBytecodeReferencesAction(JavaEditor editor) {
        super(editor);
        this.editor = editor;
    }

    @Override
    public void run(ITextSelection selection) {
        EditorSelection selected = EditorSelection.of(editor, selection);
        List<IJavaElement> elements = selected.elements();
        if (elements.size() == 1 && isMember(elements.get(0))) {
            run(elements.get(0));
            return;
        }
        List<MemberRef> references = selected.unresolvedReferences();
        if (references.isEmpty()) {
            // several candidates, a type or nothing: JDT's own handling, which calls run(IJavaElement) for members
            super.run(selection);
            return;
        }
        MemberRef first = references.get(0);
        JavaSearchScopeFactory factory = JavaSearchScopeFactory.getInstance();
        runQuery(new MemberNameQuerySpecification(first.name(), first.method(),
                first.method() ? references.stream().map(MemberRef::descriptor).collect(Collectors.toSet())
                        : Set.of(),
                factory.createWorkspaceScope(false), factory.getWorkspaceScopeDescription(false)));
    }

    @Override
    public void run(IJavaElement element) {
        if (!isMember(element)) {
            super.run(element);
            return;
        }
        JavaSearchScopeFactory factory = JavaSearchScopeFactory.getInstance();
        boolean insideJre = factory.isInsideJRE(element);
        runQuery(new MemberReferenceQuerySpecification(element, IJavaSearchConstants.REFERENCES,
                factory.createWorkspaceScope(insideJre), factory.getWorkspaceScopeDescription(insideJre)));
    }

    private static boolean isMember(IJavaElement element) {
        return element instanceof IMethod || element instanceof IField;
    }

    protected void runQuery(QuerySpecification specification) {
        BytecodeSearchIndex.getDefault().start();
        NewSearchUI.runQueryInBackground(new JavaSearchQuery(specification));
    }
}
