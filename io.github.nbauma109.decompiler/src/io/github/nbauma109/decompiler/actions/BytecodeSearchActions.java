/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.actions;

import org.eclipse.jdt.internal.ui.actions.CompositeActionGroup;
import org.eclipse.jdt.internal.ui.javaeditor.JavaEditor;
import org.eclipse.jdt.ui.actions.IJavaEditorActionDefinitionIds;
import org.eclipse.jdt.ui.actions.JavaSearchActionGroup;
import org.eclipse.jdt.ui.actions.OpenViewActionGroup;
import org.eclipse.jface.action.IAction;
import org.eclipse.ui.actions.ActionGroup;

import io.github.nbauma109.decompiler.util.ReflectionUtils;

/**
 * Replaces JDT's workspace references and call hierarchy actions in a decompiled class editor, both in its context menu
 * and behind their keyboard shortcuts, with ones that use the bytecode index.
 */
@SuppressWarnings("restriction")
public final class BytecodeSearchActions {

    private static final String REFERENCES_IN_WORKSPACE = "SearchReferencesInWorkspace"; //$NON-NLS-1$
    private static final String OPEN_CALL_HIERARCHY = "OpenCallHierarchy"; //$NON-NLS-1$

    private BytecodeSearchActions() {
    }

    public static void install(JavaEditor editor, CompositeActionGroup actionGroups) {
        Object groups = ReflectionUtils.getFieldValue(actionGroups, "fGroups"); //$NON-NLS-1$
        if (!(groups instanceof ActionGroup[] members)) {
            return;
        }
        for (ActionGroup group : members) {
            if (group instanceof JavaSearchActionGroup) {
                Object references = ReflectionUtils.getFieldValue(group, "fReferencesGroup"); //$NON-NLS-1$
                replace(editor, references, "fFindReferencesAction", REFERENCES_IN_WORKSPACE, //$NON-NLS-1$
                        new FindBytecodeReferencesAction(editor),
                        IJavaEditorActionDefinitionIds.SEARCH_REFERENCES_IN_WORKSPACE);
            } else if (group instanceof OpenViewActionGroup) {
                replace(editor, group, "fOpenCallHierarchy", OPEN_CALL_HIERARCHY, //$NON-NLS-1$
                        new OpenBytecodeCallHierarchyAction(editor),
                        IJavaEditorActionDefinitionIds.OPEN_CALL_HIERARCHY);
            }
        }
    }

    private static void replace(JavaEditor editor, Object group, String field, String actionId, IAction action,
            String definitionId) {
        if (ReflectionUtils.getFieldValue(group, field) == null) {
            return;
        }
        action.setActionDefinitionId(definitionId);
        ReflectionUtils.setFieldValue(group, field, action);
        editor.setAction(actionId, action);
    }
}
