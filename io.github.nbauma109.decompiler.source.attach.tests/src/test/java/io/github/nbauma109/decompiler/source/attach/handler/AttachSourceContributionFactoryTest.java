/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.source.attach.handler;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.expressions.EvaluationContext;
import org.eclipse.core.expressions.EvaluationResult;
import org.eclipse.core.expressions.Expression;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.resources.IProject;
import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.core.IPackageFragment;
import org.eclipse.jdt.core.IPackageFragmentRoot;
import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.action.IContributionItem;
import org.eclipse.jface.text.TextSelection;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.ui.ISelectionListener;
import org.eclipse.ui.ISelectionService;
import org.eclipse.ui.ISources;
import org.eclipse.ui.menus.IContributionRoot;
import org.eclipse.ui.services.IServiceLocator;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import io.github.nbauma109.decompiler.source.attach.testutil.SourceAttachTestSupport;
import io.github.nbauma109.decompiler.source.attach.testutil.SourceAttachTestSupport.JavaProjectSetup;
import io.github.nbauma109.decompiler.source.attach.testutil.SourceAttachTestSupport.LibrarySpec;

public class AttachSourceContributionFactoryTest {

    private final List<IProject> projects = new ArrayList<>();

    @Rule
    public TemporaryFolder directory = new TemporaryFolder();

    private JavaProjectSetup setup;
    private IPackageFragmentRoot binary;
    private IPackageFragmentRoot attached;
    private final SelectionFixture selection = new SelectionFixture();

    @Before
    public void setUp() throws IOException, CoreException {
        File fixture = SourceAttachTestSupport.resolveBundleEntryAsFile(
                "io.github.nbauma109.decompiler.source.attach.tests", "target/lib/commons-io.jar");
        File first = new File(directory.getRoot(), "first.jar");
        File second = new File(directory.getRoot(), "second.jar");
        Files.copy(fixture.toPath(), first.toPath());
        Files.copy(fixture.toPath(), second.toPath());
        File source = directory.newFile("sources.jar");
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(source.toPath()))) {
            output.putNextEntry(new JarEntry("org/apache/commons/io/FileUtils.java"));
            output.write("package org.apache.commons.io; public class FileUtils {}"
                    .getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        setup = SourceAttachTestSupport.createJavaProjectWithLibraries("attach-contribution-project", projects,
                new LibrarySpec(first, null), new LibrarySpec(second, source));
        binary = setup.roots().get(0);
        attached = setup.roots().get(1);
    }

    @After
    public void tearDown() throws CoreException {
        for (IProject project : projects) {
            if (project.exists()) {
                project.delete(true, true, null);
            }
        }
    }

    @Test
    public void rootContributionIsVisibleOnlyWithoutExistingSource() throws CoreException {
        assertVisibility(new StructuredSelection(binary), EvaluationResult.TRUE);
        assertVisibility(new StructuredSelection(attached), EvaluationResult.FALSE);
        assertTrue(contributions(new StructuredSelection(List.of(binary, attached))).items.isEmpty());
    }

    @Test
    public void classAndPackageContributionsFollowSourceAttachment() throws CoreException {
        IPackageFragment firstPackage = SourceAttachTestSupport.findAnyPackageWithClasses(binary);
        IPackageFragment secondPackage = SourceAttachTestSupport.findAnyPackageWithClasses(attached);
        IClassFile firstClass = firstPackage.getClassFiles()[0];
        IClassFile secondClass = secondPackage.getClassFiles()[0];
        assertVisibility(new StructuredSelection(firstClass), EvaluationResult.TRUE);
        assertVisibility(new StructuredSelection(firstPackage), EvaluationResult.TRUE);
        assertVisibility(new StructuredSelection(secondClass), EvaluationResult.FALSE);
        assertVisibility(new StructuredSelection(secondPackage), EvaluationResult.FALSE);
        assertVisibility(new StructuredSelection(List.of(firstClass, secondClass)), EvaluationResult.FALSE);
    }

    @Test
    public void unrelatedAndNonStructuredSelectionsHaveNoContribution() {
        for (ISelection value : List.of(StructuredSelection.EMPTY, new TextSelection(0, 1),
                new StructuredSelection("unrelated"))) {
            assertTrue(contributions(value).items.isEmpty());
        }
        assertFalse(new AttachSourceAction(null).isEnabled());
        assertTrue(new AttachSourceAction(List.of()).isEnabled());
        new AttachSourceAction(null).run();
        new AttachSourceAction(List.of()).run();
        new AttachSourceAction(List.of("unrelated")).run();
    }

    @Test
    public void handlerSkipsNonBinaryElementsAndAlreadyAttachedSources() throws Exception {
        JavaSourceAttacherHandler handler = new JavaSourceAttacherHandler();
        assertNull(handler.execute(event(new TextSelection(0, 1))));
        assertNull(handler.execute(event(new StructuredSelection(attached))));
        assertNull(handler.execute(event(new StructuredSelection(SourceAttachTestSupport.findAnyClassFileInRoot(binary)))));
        assertTrue(new AttachSourceHandler().syncAttachSource(attached));
    }

    private static ExecutionEvent event(ISelection value) {
        EvaluationContext context = new EvaluationContext(null, new Object());
        context.addVariable(ISources.ACTIVE_CURRENT_SELECTION_NAME, value);
        return new ExecutionEvent(null, Map.of(), null, context);
    }

    private void assertVisibility(ISelection value, EvaluationResult expected) throws CoreException {
        Contributions contributions = contributions(value);
        assertEquals(1, contributions.items.size());
        IContributionItem item = contributions.items.get(0);
        try {
            assertTrue(item instanceof ActionContributionItem);
            assertEquals(expected, contributions.expression.evaluate(new EvaluationContext(null, new Object())));
        } finally {
            item.dispose();
        }
    }

    private Contributions contributions(ISelection value) {
        selection.current = value;
        Contributions result = new Contributions();
        new AttachSourceContributionFactory().createContributionItems(selection, result);
        return result;
    }

    private static final class Contributions implements IContributionRoot {
        private final List<IContributionItem> items = new ArrayList<>();
        private Expression expression;

        @Override
        public void addContributionItem(IContributionItem item, Expression visibility) {
            items.add(item);
            expression = visibility;
        }

        @Override
        public void registerVisibilityForChild(IContributionItem item, Expression visibility) {
            throw new UnsupportedOperationException("Only top-level contributions are expected");
        }
    }

    private static final class SelectionFixture implements ISelectionService, IServiceLocator {
        private ISelection current = StructuredSelection.EMPTY;

        @Override
        public <T> T getService(Class<T> type) {
            return type.cast(this);
        }

        @Override
        public boolean hasService(Class<?> type) {
            return type == ISelectionService.class;
        }

        @Override
        public ISelection getSelection() {
            return current;
        }

        @Override
        public ISelection getSelection(String partId) {
            return current;
        }

        @Override
        public void addSelectionListener(ISelectionListener listener) {
            throw unsupportedListener();
        }

        @Override
        public void addSelectionListener(String partId, ISelectionListener listener) {
            throw unsupportedListener();
        }

        @Override
        public void removeSelectionListener(ISelectionListener listener) {
            throw unsupportedListener();
        }

        @Override
        public void removeSelectionListener(String partId, ISelectionListener listener) {
            throw unsupportedListener();
        }

        @Override
        public void addPostSelectionListener(ISelectionListener listener) {
            throw unsupportedListener();
        }

        @Override
        public void addPostSelectionListener(String partId, ISelectionListener listener) {
            throw unsupportedListener();
        }

        @Override
        public void removePostSelectionListener(ISelectionListener listener) {
            throw unsupportedListener();
        }

        @Override
        public void removePostSelectionListener(String partId, ISelectionListener listener) {
            throw unsupportedListener();
        }

        private static UnsupportedOperationException unsupportedListener() {
            return new UnsupportedOperationException("The fixture does not publish selection changes");
        }
    }
}
