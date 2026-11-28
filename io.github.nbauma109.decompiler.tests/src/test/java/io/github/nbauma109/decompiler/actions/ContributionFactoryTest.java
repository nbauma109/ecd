/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.actions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.expressions.EvaluationContext;
import org.eclipse.core.expressions.EvaluationResult;
import org.eclipse.core.expressions.Expression;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.core.IPackageFragment;
import org.eclipse.jface.action.ActionContributionItem;
import org.eclipse.jface.action.IContributionItem;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.jface.text.TextSelection;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.ISelectionListener;
import org.eclipse.ui.ISelectionService;
import org.eclipse.ui.menus.IContributionRoot;
import org.eclipse.ui.services.IServiceLocator;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import io.github.nbauma109.decompiler.editor.DecompilerType;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport.BundleJarProjectSetup;

public class ContributionFactoryTest {

    private BundleJarProjectSetup first;
    private BundleJarProjectSetup second;
    private IPackageFragment fragment;
    private IClassFile classFile;
    private final SelectionService selection = new SelectionService();
    private final IServiceLocator services = new SelectionLocator(selection);

    @Before
    public void setUp() throws Exception {
        first = DecompilerTestSupport.createJavaProjectWithBundleJar("io.github.nbauma109.decompiler.tests",
                "src/test/resources/test.jar", "contribution-first-project");
        second = DecompilerTestSupport.createJavaProjectWithBundleJar("io.github.nbauma109.decompiler.tests",
                "src/test/resources/test.jar", "contribution-second-project");
        fragment = first.jarRoot().getPackageFragment("test");
        classFile = fragment.getClassFile("Test.class");
        assertTrue(classFile.exists());
    }

    @After
    public void tearDown() throws Exception {
        delete(first);
        delete(second);
    }

    @Test
    public void exportContributesForOneArchiveOnly() throws Exception {
        assertExport(new StructuredSelection(first.jarRoot()), EvaluationResult.TRUE);
        assertNoExport(new StructuredSelection(List.of(first.jarRoot(), second.jarRoot())));
    }

    @Test
    public void exportContributesForClassAndPackageSelections() throws Exception {
        assertExport(new StructuredSelection(classFile), EvaluationResult.TRUE);
        assertExport(new StructuredSelection(fragment), EvaluationResult.TRUE);
        assertExport(new StructuredSelection(List.of(classFile,
                second.jarRoot().getPackageFragment("test"))), EvaluationResult.FALSE);
    }

    @Test
    public void ignoresEmptyTextAndUnrelatedSelections() {
        for (ISelection value : List.of(StructuredSelection.EMPTY, new TextSelection(0, 1),
                new StructuredSelection("unrelated"))) {
            assertNoExport(value);
            selection.current = value;
            Contributions contributions = new Contributions();
            new OpenClassWithContributionFactory().createContributionItems(services, contributions);
            assertTrue(contributions.items.isEmpty());
        }
    }

    @Test
    public void openWithVisibilityFollowsCurrentSelection() throws Exception {
        selection.current = new StructuredSelection(classFile);
        Contributions contributions = new Contributions();
        new OpenClassWithContributionFactory().createContributionItems(services, contributions);
        assertEquals(1, contributions.items.size());
        try {
            assertTrue(contributions.items.get(0) instanceof MenuManager);
            assertEquals(EvaluationResult.TRUE, contributions.evaluate());
            selection.current = new StructuredSelection(fragment);
            assertEquals(EvaluationResult.TRUE, contributions.evaluate());
            selection.current = new StructuredSelection(first.jarRoot());
            assertEquals(EvaluationResult.TRUE, contributions.evaluate());
            selection.current = StructuredSelection.EMPTY;
            assertEquals(EvaluationResult.FALSE, contributions.evaluate());
            selection.current = new StructuredSelection("unrelated");
            assertEquals(EvaluationResult.FALSE, contributions.evaluate());
            selection.current = new TextSelection(0, 1);
            assertEquals(EvaluationResult.FALSE, contributions.evaluate());
        } finally {
            contributions.items.get(0).dispose();
        }
    }

    @Test
    public void openWithDoesNotContributeForMultipleClasses() {
        selection.current = new StructuredSelection(List.of(classFile, fragment.getClassFile("Test$Inner1.class")));
        Contributions contributions = new Contributions();
        new OpenClassWithContributionFactory().createContributionItems(services, contributions);
        assertTrue(contributions.items.isEmpty());
    }

    @Test
    public void openWithMenuPopulatesActionsForEachAvailableDecompiler() {
        selection.current = new StructuredSelection(classFile);
        DecompilerTestSupport.runOnUiThread(() -> {
            Contributions contributions = new Contributions();
            new OpenClassWithContributionFactory().createContributionItems(services, contributions);
            assertEquals(1, contributions.items.size());
            MenuManager manager = (MenuManager) contributions.items.get(0);
            Shell shell = new Shell(Display.getDefault());
            try {
                Menu menu = manager.createContextMenu(shell);
                menu.notifyListeners(SWT.Show, new Event());
                Set<String> labels = new HashSet<>();
                for (MenuItem item : menu.getItems()) {
                    labels.add(item.getText());
                }
                assertEquals(DecompilerType.getDecompilerTypes(), labels);
            } finally {
                manager.dispose();
                shell.dispose();
            }
        });
    }

    private void assertExport(ISelection value, EvaluationResult expected) throws Exception {
        Contributions contributions = export(value);
        assertEquals(1, contributions.items.size());
        try {
            assertTrue(contributions.items.get(0) instanceof ActionContributionItem);
            assertEquals(expected, contributions.evaluate());
        } finally {
            contributions.items.get(0).dispose();
        }
    }

    private void assertNoExport(ISelection value) {
        assertTrue(export(value).items.isEmpty());
    }

    private Contributions export(ISelection value) {
        selection.current = value;
        AtomicReference<Contributions> result = new AtomicReference<>();
        DecompilerTestSupport.runOnUiThread(() -> {
            Contributions contributions = new Contributions();
            new ExportSourceContributionFactory().createContributionItems(services, contributions);
            result.set(contributions);
        });
        return result.get();
    }

    private static void delete(BundleJarProjectSetup setup) throws CoreException {
        if (setup != null && setup.project().exists()) {
            setup.project().delete(true, true, null);
        }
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
            expression = visibility;
        }

        private EvaluationResult evaluate() throws CoreException {
            return expression.evaluate(new EvaluationContext(null, new Object()));
        }
    }

    private static final class SelectionLocator implements IServiceLocator {
        private final ISelectionService selectionService;

        private SelectionLocator(ISelectionService selectionService) {
            this.selectionService = selectionService;
        }

        @Override
        public <T> T getService(Class<T> type) {
            return type.cast(selectionService);
        }

        @Override
        public boolean hasService(Class<?> type) {
            return type == ISelectionService.class;
        }
    }

    private static final class SelectionService implements ISelectionService {
        private ISelection current = StructuredSelection.EMPTY;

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
            throw new UnsupportedOperationException("Selection listeners are not required for menu evaluation");
        }

        @Override
        public void addSelectionListener(String partId, ISelectionListener listener) {
            throw new UnsupportedOperationException("Selection listeners are not required for menu evaluation");
        }

        @Override
        public void removeSelectionListener(ISelectionListener listener) {
            throw new UnsupportedOperationException("Selection listeners are not required for menu evaluation");
        }

        @Override
        public void removeSelectionListener(String partId, ISelectionListener listener) {
            throw new UnsupportedOperationException("Selection listeners are not required for menu evaluation");
        }

        @Override
        public void addPostSelectionListener(ISelectionListener listener) {
            throw new UnsupportedOperationException("Selection listeners are not required for menu evaluation");
        }

        @Override
        public void addPostSelectionListener(String partId, ISelectionListener listener) {
            throw new UnsupportedOperationException("Selection listeners are not required for menu evaluation");
        }

        @Override
        public void removePostSelectionListener(ISelectionListener listener) {
            throw new UnsupportedOperationException("Selection listeners are not required for menu evaluation");
        }

        @Override
        public void removePostSelectionListener(String partId, ISelectionListener listener) {
            throw new UnsupportedOperationException("Selection listeners are not required for menu evaluation");
        }
    }
}
