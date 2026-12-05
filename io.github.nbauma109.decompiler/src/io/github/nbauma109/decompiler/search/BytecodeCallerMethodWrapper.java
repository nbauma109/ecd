/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.search;

import java.util.HashMap;
import java.util.Map;

import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.SubMonitor;
import org.eclipse.jdt.core.IField;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IMember;
import org.eclipse.jdt.core.IMethod;
import org.eclipse.jdt.core.search.IJavaSearchConstants;
import org.eclipse.jdt.internal.corext.callhierarchy.CallerMethodWrapper;
import org.eclipse.jdt.internal.corext.callhierarchy.MethodCall;
import org.eclipse.jdt.internal.corext.callhierarchy.MethodWrapper;

import io.github.nbauma109.decompiler.JavaDecompilerPlugin;

/**
 * A call hierarchy node whose callers are those found by JDT plus those recorded in the bytecode index, which is
 * searched by name and descriptor. JDT offers no extension point for call hierarchy callers.
 */
@SuppressWarnings("restriction")
public class BytecodeCallerMethodWrapper extends CallerMethodWrapper {

    public BytecodeCallerMethodWrapper(MethodWrapper parent, MethodCall methodCall) {
        super(parent, methodCall);
    }

    @Override
    public MethodWrapper createMethodWrapper(MethodCall methodCall) {
        return new BytecodeCallerMethodWrapper(this, methodCall);
    }

    @Override
    protected Map<String, MethodCall> findChildren(IProgressMonitor monitor) {
        SubMonitor progress = SubMonitor.convert(monitor, 2);
        Map<String, MethodCall> children = new HashMap<>(super.findChildren(progress.split(1)));
        IMember member = getMember();
        if (member instanceof IMethod || member instanceof IField) {
            progress.subTask("Searching the bytecode index"); //$NON-NLS-1$
            try {
                int limitTo = member instanceof IField ? getFieldSearchMode() : IJavaSearchConstants.REFERENCES;
                ApplicationLibrarySearchParticipant.forEachReference(new MemberReferenceQuerySpecification(member,
                        limitTo, getSearchScope(), ""), progress.split(1), entry -> { //$NON-NLS-1$
                            IJavaElement caller = entry.getElement();
                            if (caller instanceof IMember callingMember) {
                                children.computeIfAbsent(callingMember.getHandleIdentifier(),
                                        ignored -> new MethodCall(callingMember));
                            }
                        });
            } catch (CoreException e) {
                JavaDecompilerPlugin.logError(e, "Failed to search the bytecode index for callers"); //$NON-NLS-1$
            }
        }
        return children;
    }
}
