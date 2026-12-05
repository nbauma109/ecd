/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.search;

import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.search.IJavaSearchScope;
import org.eclipse.jdt.ui.search.ElementQuerySpecification;

/**
 * Searches for a member selected in decompiled code. JDT searches sources as it does for any element, whereas the
 * bytecode index is searched by member name (and descriptor for methods) whatever the declaring type: an instruction
 * names the static type of its receiver, which is often a subtype or a supertype of the type declaring the member.
 * Constructors still require their declaring type.
 */
public class MemberReferenceQuerySpecification extends ElementQuerySpecification {

    public MemberReferenceQuerySpecification(IJavaElement element, int limitTo, IJavaSearchScope scope,
            String scopeDescription) {
        super(element, limitTo, scope, scopeDescription);
    }
}
