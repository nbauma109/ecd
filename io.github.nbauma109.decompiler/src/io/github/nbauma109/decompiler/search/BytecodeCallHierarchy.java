/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.search;

import org.eclipse.jdt.core.IField;
import org.eclipse.jdt.core.IMember;
import org.eclipse.jdt.core.search.IJavaSearchConstants;
import org.eclipse.jdt.internal.corext.callhierarchy.MethodCall;
import org.eclipse.jdt.internal.corext.callhierarchy.MethodWrapper;
import org.eclipse.jdt.internal.ui.callhierarchy.CallHierarchyUI;
import org.eclipse.jdt.internal.ui.callhierarchy.CallHierarchyViewPart;
import org.eclipse.ui.IWorkbenchWindow;

import io.github.nbauma109.decompiler.util.ReflectionUtils;

/**
 * Opens JDT's Call Hierarchy view with caller roots that also search the bytecode index. The view only builds its own
 * roots from the input members, so they are replaced after it has opened.
 */
@SuppressWarnings("restriction")
public final class BytecodeCallHierarchy {

    // CallHierarchyViewPart.CALL_MODE_CALLERS is not visible
    private static final int CALL_MODE_CALLERS = 0;

    private BytecodeCallHierarchy() {
    }

    public static CallHierarchyViewPart open(IMember[] members, IWorkbenchWindow window) {
        BytecodeSearchIndex.getDefault().start();
        CallHierarchyViewPart view = members.length == 1
                ? CallHierarchyUI.openView(members, window)
                        : CallHierarchyUI.openSelectionDialog(members, window);
        if (view == null || view.getInputElements() == null) {
            return view;
        }
        ReflectionUtils.invokeMethod(view, "setCallMode", int.class, CALL_MODE_CALLERS); //$NON-NLS-1$
        Object fieldMode = ReflectionUtils.getFieldValue(view, "fCurrentFieldMode"); //$NON-NLS-1$
        ReflectionUtils.setFieldValue(view, "fCallerRoots", createRoots(view.getInputElements(), //$NON-NLS-1$
                fieldMode instanceof Integer mode ? mode : IJavaSearchConstants.REFERENCES));
        ReflectionUtils.invokeMethod(view, "updateView"); //$NON-NLS-1$
        return view;
    }

    public static MethodWrapper[] createRoots(IMember[] members, int fieldSearchMode) {
        MethodWrapper[] roots = new MethodWrapper[members.length];
        for (int i = 0; i < members.length; i++) {
            roots[i] = new BytecodeCallerMethodWrapper(null, new MethodCall(members[i]));
            if (members[i] instanceof IField) {
                roots[i].setFieldSearchMode(fieldSearchMode);
            }
        }
        return roots;
    }
}
