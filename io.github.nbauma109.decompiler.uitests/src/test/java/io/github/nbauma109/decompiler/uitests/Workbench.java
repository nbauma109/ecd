/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.uitests;


import java.util.ArrayList;
import java.util.List;

import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.internal.ui.javaeditor.EditorUtility;
import org.eclipse.search.ui.NewSearchUI;
import org.eclipse.search.ui.ISearchQuery;
import org.eclipse.swt.SWT;
import org.eclipse.swtbot.eclipse.finder.SWTWorkbenchBot;
import org.eclipse.swtbot.eclipse.finder.widgets.SWTBotEclipseEditor;
import org.eclipse.swtbot.eclipse.finder.widgets.SWTBotView;
import org.eclipse.swtbot.swt.finder.finders.UIThreadRunnable;
import org.eclipse.swtbot.swt.finder.waits.DefaultCondition;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotTreeItem;
import org.eclipse.ui.IViewReference;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.PartInitException;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.WorkbenchException;

import io.github.nbauma109.decompiler.JavaDecompilerPlugin;

/** The gestures and observations shared by the GUI tests. */
@SuppressWarnings("restriction")
final class Workbench {

    static final String SEARCH_VIEW = "org.eclipse.search.ui.views.SearchView";
    static final String CALL_HIERARCHY_VIEW = "org.eclipse.jdt.callhierarchy.view";
    private static final String INTRO_VIEW = "org.eclipse.ui.internal.introview";
    private static final long TIMEOUT = 60_000L;

    final SWTWorkbenchBot bot = new SWTWorkbenchBot();
    private String caret;

    void reset() {
        bot.closeAllShells();
        UIThreadRunnable.syncExec(() -> {
            for (ISearchQuery query : NewSearchUI.getQueries()) {
                NewSearchUI.removeQuery(query);
            }
            IWorkbenchPage page = page();
            page.closeAllEditors(false);
            for (IViewReference view : page.getViewReferences()) {
                if (SEARCH_VIEW.equals(view.getId()) || CALL_HIERARCHY_VIEW.equals(view.getId())
                        || INTRO_VIEW.equals(view.getId())) {
                    page.hideView(view);
                }
            }
            try {
                PlatformUI.getWorkbench().showPerspective("org.eclipse.jdt.ui.JavaPerspective",
                        page.getWorkbenchWindow());
            } catch (WorkbenchException e) {
                throw new IllegalStateException(e);
            }
            page.getWorkbenchWindow().getShell().forceActive();
        });
    }

    private static IWorkbenchPage page() {
        return PlatformUI.getWorkbench().getWorkbenchWindows()[0].getActivePage();
    }

    SWTBotEclipseEditor open(IClassFile classFile) {
        UIThreadRunnable.syncExec(() -> {
            try {
                page().openEditor(EditorUtility.getEditorInput(classFile), JavaDecompilerPlugin.EDITOR_ID);
            } catch (PartInitException e) {
                throw new IllegalStateException(e);
            }
        });
        SWTBotEclipseEditor editor = bot.activeEditor().toTextEditor();
        bot.waitUntil(new DefaultCondition() {
            @Override
            public boolean test() {
                return editor.getText().contains("class ");
            }

            @Override
            public String getFailureMessage() {
                return "No decompiled source: " + editor.getText();
            }
        }, TIMEOUT);
        return editor;
    }

    /** Puts the caret {@code shift} characters into the first occurrence of {@code text}. */
    void placeCaret(SWTBotEclipseEditor editor, String text, int shift) {
        List<String> lines = editor.getLines();
        for (int line = 0; line < lines.size(); line++) {
            int column = lines.get(line).indexOf(text);
            if (column >= 0) {
                editor.setFocus();
                editor.navigateTo(line, column + shift);
                caret = editor.cursorPosition().toString();
                return;
            }
        }
        throw new AssertionError('"' + text + "\" not found in:\n" + editor.getText());
    }

    void pressFindReferences(SWTBotEclipseEditor editor) {
        editor.pressShortcut(SWT.MOD1 | SWT.SHIFT, 'g');
    }

    void pressOpenCallHierarchy(SWTBotEclipseEditor editor) {
        editor.pressShortcut(SWT.MOD1 | SWT.MOD3, 'h');
    }

    /** Waits until the Search view lists an element containing {@code expected} and returns all listed labels. */
    List<String> searchResultsContaining(String expected) {
        List<String> labels = new ArrayList<>();
        bot.waitUntil(new DefaultCondition() {
            @Override
            public boolean test() {
                labels.clear();
                SWTBotView view = Workbench.this.bot.viewById(SEARCH_VIEW);
                collect(view.bot().tree().getAllItems(), labels);
                return contains(labels, expected);
            }

            @Override
            public String getFailureMessage() {
                return "No search result containing " + expected + " in " + labels;
            }
        }, TIMEOUT);
        return labels;
    }

    private static void collect(SWTBotTreeItem[] items, List<String> labels) {
        for (SWTBotTreeItem item : items) {
            labels.add(item.getText());
            item.expand();
            collect(item.getItems(), labels);
        }
    }

    SWTBotTreeItem hierarchyRoot(String expected) {
        bot.waitUntil(new DefaultCondition() {
            @Override
            public boolean test() {
                SWTBotTreeItem[] items = Workbench.this.bot.viewById(CALL_HIERARCHY_VIEW).bot().tree().getAllItems();
                return items.length > 0 && items[0].getText().contains(expected);
            }

            @Override
            public String getFailureMessage() {
                SWTBotTreeItem[] items = Workbench.this.bot.viewById(CALL_HIERARCHY_VIEW).bot().tree().getAllItems();
                return "The call hierarchy is not rooted on " + expected + " but on "
                        + (items.length > 0 ? items[0].getText() : "nothing") + "; caret placed at " + caret
                        + ", now at " + Workbench.this.bot.activeEditor().toTextEditor().cursorPosition();
            }
        }, TIMEOUT);
        return Workbench.this.bot.viewById(CALL_HIERARCHY_VIEW).bot().tree().getAllItems()[0];
    }

    /** Expands a call hierarchy node and waits for a caller containing {@code expected}. */
    SWTBotTreeItem caller(SWTBotTreeItem node, String expected) {
        node.expand();
        bot.waitUntil(new DefaultCondition() {
            @Override
            public boolean test() {
                return contains(node.getNodes(), expected);
            }

            @Override
            public String getFailureMessage() {
                return "No caller containing " + expected + " in " + node.getNodes();
            }
        }, TIMEOUT);
        for (SWTBotTreeItem child : node.getItems()) {
            if (child.getText().contains(expected)) {
                return child;
            }
        }
        throw new AssertionError(expected);
    }

    static boolean contains(List<String> labels, String expected) {
        return labels.stream().anyMatch(label -> label.contains(expected));
    }
}
