/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.actions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Menu;
import org.eclipse.swt.widgets.MenuItem;
import org.eclipse.swt.widgets.Shell;
import org.junit.Test;

import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport;

import io.github.nbauma109.decompiler.editor.DecompilerType;

public class SubMenuCreatorTest {

    @Test
    public void cascadeMenuRebuildsDecompilerEntriesWhenShown() {
        DecompilerTestSupport.runOnUiThread(() -> {
            Shell shell = new Shell(Display.getDefault());
            SubMenuCreator creator = new SubMenuCreator();
            try {
                Menu parent = new Menu(shell, SWT.POP_UP);
                Menu menu = creator.getMenu(parent);
                int expected = DecompilerType.getDecompilerTypes().size();
                assertEquals(expected, menu.getItemCount());
                MenuItem previous = menu.getItem(0);

                menu.notifyListeners(SWT.Show, new Event());

                assertTrue(previous.isDisposed());
                assertEquals(expected, menu.getItemCount());
            } finally {
                creator.dispose();
                shell.dispose();
            }
        });
    }

    @Test
    public void dropDownMenuIncludesDecompilerAndSourceActionsAndDisposesCleanly() {
        DecompilerTestSupport.runOnUiThread(() -> {
            Shell shell = new Shell(Display.getDefault());
            SubMenuCreator creator = new SubMenuCreator();
            try {
                Menu menu = creator.getMenu(shell);
                menu.notifyListeners(SWT.Show, new Event());
                assertTrue(menu.getItemCount() >= DecompilerType.getDecompilerTypes().size() + 3);
                assertSame(menu, creator.getMenu(shell));
                creator.dispose();
                assertTrue(menu.isDisposed());
                creator.dispose();
            } finally {
                creator.dispose();
                shell.dispose();
            }
        });
    }
}
