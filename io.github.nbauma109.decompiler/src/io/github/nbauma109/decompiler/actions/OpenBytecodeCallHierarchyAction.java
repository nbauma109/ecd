/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.actions;

import org.eclipse.jdt.core.IMember;
import org.eclipse.jdt.internal.ui.callhierarchy.OpenCallHierarchyAction;
import org.eclipse.jdt.internal.ui.javaeditor.JavaEditor;
import org.eclipse.jface.text.ITextSelection;

import io.github.nbauma109.decompiler.search.BytecodeCallHierarchy;

/** Open Call Hierarchy for decompiled code: callers are also searched in the bytecode index. */
@SuppressWarnings("restriction")
public class OpenBytecodeCallHierarchyAction extends OpenCallHierarchyAction {

    private final JavaEditor editor;

    public OpenBytecodeCallHierarchyAction(JavaEditor editor) {
        super(editor);
        this.editor = editor;
    }

    @Override
    public void run(ITextSelection selection) {
        IMember[] members = EditorSelection.of(editor, selection).callHierarchyMembers();
        if (members.length == 0) {
            super.run(selection);
            return;
        }
        openCallHierarchy(members);
    }

    protected void openCallHierarchy(IMember[] members) {
        BytecodeCallHierarchy.open(members, editor.getSite().getWorkbenchWindow());
    }
}
