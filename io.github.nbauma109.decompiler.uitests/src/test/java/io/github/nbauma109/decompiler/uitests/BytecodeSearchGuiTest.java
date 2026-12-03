/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.uitests;


import static org.junit.Assert.assertFalse;

import java.util.List;

import org.eclipse.swt.SWT;
import org.eclipse.swtbot.eclipse.finder.widgets.SWTBotEclipseEditor;
import org.eclipse.swtbot.swt.finder.junit.SWTBotJunit4ClassRunner;
import org.eclipse.swtbot.swt.finder.waits.DefaultCondition;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotShell;
import org.eclipse.swtbot.swt.finder.widgets.SWTBotTreeItem;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;

/** References and call hierarchy in the decompiled class editor, driven by key presses, menus and views. */
@RunWith(SWTBotJunit4ClassRunner.class)
public class BytecodeSearchGuiTest {

    private static FixtureProject fixture;

    private final Workbench workbench = new Workbench();

    @BeforeClass
    public static void createProject() throws Exception {
        fixture = FixtureProject.create("bytecode-search-gui");
    }

    @AfterClass
    public static void deleteProject() throws Exception {
        new Workbench().reset();
        fixture.close();
    }

    @Before
    public void resetWorkbench() {
        workbench.reset();
    }

    @Test
    public void ctrlShiftGSearchesAMethodByNameAndDescriptor() {
        SWTBotEclipseEditor editor = open("User");
        workbench.placeCaret(editor, "help()", 1);

        workbench.pressFindReferences(editor);

        List<String> results = workbench.searchResultsContaining("useNoArgument");
        assertFalse(results.toString(), Workbench.contains(results, "useArgument"));
    }

    @Test
    public void contextMenuReferencesWorkspaceRunsTheBytecodeSearch() {
        SWTBotEclipseEditor editor = open("User");
        workbench.placeCaret(editor, "help()", 1);

        editor.contextMenu("References").menu("Workspace").click();

        List<String> results = workbench.searchResultsContaining("useNoArgument");
        assertFalse(results.toString(), Workbench.contains(results, "useArgument"));
    }

    @Test
    public void ctrlShiftGFindsAFieldReadThroughASubclass() {
        SWTBotEclipseEditor editor = open("User");
        workbench.placeCaret(editor, ".count", 2);

        workbench.pressFindReferences(editor);

        workbench.searchResultsContaining("useNoArgument");
    }

    @Test
    public void ctrlShiftGOnAMethodOfAMissingTypeSearchesByBytecodeName() {
        SWTBotEclipseEditor editor = open("Broken");
        workbench.placeCaret(editor, "gone(", 1);

        workbench.pressFindReferences(editor);

        workbench.searchResultsContaining("useMissing");
    }

    @Test
    public void ctrlShiftGOnAFieldOfAMissingTypeSearchesByBytecodeName() {
        SWTBotEclipseEditor editor = open("Broken");
        workbench.placeCaret(editor, "Missing.flag", "Missing.".length() + 1);

        workbench.pressFindReferences(editor);

        workbench.searchResultsContaining("readMissing");
    }

    @Test
    public void ctrlShiftGOnATypeKeepsJdtsTypeSearch() {
        SWTBotEclipseEditor editor = open("User");
        workbench.placeCaret(editor, "Sub ", 1);

        workbench.pressFindReferences(editor);

        workbench.searchResultsContaining("useArgument");
    }

    @Test
    public void ctrlAltHShowsBytecodeCallersAtEveryLevel() {
        SWTBotEclipseEditor editor = open("User");
        workbench.placeCaret(editor, "help()", 1);

        workbench.pressOpenCallHierarchy(editor);

        SWTBotTreeItem root = workbench.hierarchyRoot("help()");
        SWTBotTreeItem user = workbench.caller(root, "useNoArgument");
        assertFalse(root.getNodes().toString(), Workbench.contains(root.getNodes(), "useArgument"));
        workbench.caller(user, "callTheUser");
    }

    @Test
    public void contextMenuOpenCallHierarchyShowsBytecodeCallers() {
        SWTBotEclipseEditor editor = open("User");
        workbench.placeCaret(editor, "help()", 1);

        editor.contextMenu("Open Call Hierarchy").click();

        workbench.caller(workbench.hierarchyRoot("help()"), "useNoArgument");
    }

    @Test
    public void doubleClickingABytecodeCallerOpensItsClass() {
        SWTBotEclipseEditor editor = open("Base");
        workbench.placeCaret(editor, "help()", 1);
        workbench.pressOpenCallHierarchy(editor);

        workbench.caller(workbench.hierarchyRoot("help()"), "useNoArgument").doubleClick();

        workbench.bot.waitUntil(new DefaultCondition() {
            @Override
            public boolean test() {
                return workbench.bot.activeEditor().getTitle().startsWith("User");
            }

            @Override
            public String getFailureMessage() {
                return "Active editor: " + workbench.bot.activeEditor().getTitle();
            }
        });
    }

    /** Known limitation: JDT rebuilds the roots itself, without the callers found in the bytecode index. */
    @Test
    public void refreshingTheViewFallsBackToJdtsCallers() {
        SWTBotEclipseEditor editor = open("Base");
        workbench.placeCaret(editor, "help()", 1);
        workbench.pressOpenCallHierarchy(editor);
        workbench.caller(workbench.hierarchyRoot("help()"), "useNoArgument");

        workbench.bot.viewById(Workbench.CALL_HIERARCHY_VIEW).toolbarButton("Refresh View").click();

        SWTBotTreeItem root = workbench.hierarchyRoot("help()");
        root.expand();
        workbench.bot.waitUntil(new DefaultCondition() {
            @Override
            public boolean test() {
                return !Workbench.contains(root.getNodes(), "...")
                        && !Workbench.contains(root.getNodes(), "useNoArgument");
            }

            @Override
            public String getFailureMessage() {
                return "Callers after refresh: " + root.getNodes();
            }
        });
    }

    @Test
    public void ctrlAltHOnAnUnresolvedCallResolvesTheMethodFromBytecode() {
        SWTBotEclipseEditor editor = open("Broken");
        workbench.placeCaret(editor, ".help()", 2);

        workbench.pressOpenCallHierarchy(editor);

        workbench.caller(workbench.hierarchyRoot("help()"), "chain");
    }

    @Test
    public void ctrlAltHAsksWhichOfSeveralBytecodeCandidatesToOpen() {
        SWTBotEclipseEditor editor = open("Both");
        workbench.placeCaret(editor, ".help()", 2);

        workbench.pressOpenCallHierarchy(editor);

        SWTBotShell dialog = workbench.bot.shell("Open In Call Hierarchy");
        dialog.activate();
        dialog.bot().table().select(0);
        dialog.bot().button("OK").click();
        workbench.hierarchyRoot("help(");
    }

    @Test
    public void ctrlAltHOnBlankSpaceOpensTheEnclosingMethod() {
        SWTBotEclipseEditor editor = open("User");
        workbench.placeCaret(editor, "help()", 0);
        editor.pressShortcut(SWT.NONE, SWT.HOME, (char) 0);
        editor.pressShortcut(SWT.NONE, SWT.HOME, (char) 0);

        workbench.pressOpenCallHierarchy(editor);

        workbench.caller(workbench.hierarchyRoot("useNoArgument"), "callTheUser");
    }

    @Test
    public void ctrlAltHOnATypeKeepsJdtsBehaviour() {
        SWTBotEclipseEditor editor = open("User");
        workbench.placeCaret(editor, "Sub ", 1);

        workbench.pressOpenCallHierarchy(editor);

        workbench.hierarchyRoot("Sub");
    }

    private SWTBotEclipseEditor open(String simpleName) {
        return workbench.open(fixture.classFile(simpleName));
    }
}
