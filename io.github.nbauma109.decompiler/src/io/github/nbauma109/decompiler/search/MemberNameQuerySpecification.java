/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.search;

import java.util.Set;

import org.eclipse.jdt.core.search.IJavaSearchConstants;
import org.eclipse.jdt.core.search.IJavaSearchScope;
import org.eclipse.jdt.ui.search.PatternQuerySpecification;

/**
 * Searches for a member that JDT cannot resolve from the decompiled source, using the name and the descriptors read
 * from the bytecode of the class being displayed.
 */
public class MemberNameQuerySpecification extends PatternQuerySpecification {

    private final Set<String> descriptors;

    public MemberNameQuerySpecification(String name, boolean method, Set<String> descriptors, IJavaSearchScope scope,
            String scopeDescription) {
        super(name, method ? IJavaSearchConstants.METHOD : IJavaSearchConstants.FIELD, true,
                IJavaSearchConstants.REFERENCES, scope, scopeDescription);
        this.descriptors = Set.copyOf(descriptors);
    }

    /** The accepted method descriptors; empty when any descriptor matches, as for fields. */
    public Set<String> getDescriptors() {
        return descriptors;
    }
}
