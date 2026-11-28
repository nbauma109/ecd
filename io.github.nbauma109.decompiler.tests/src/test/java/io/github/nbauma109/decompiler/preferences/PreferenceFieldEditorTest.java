/*******************************************************************************
 * Copyright (c) 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.jface.preference.FieldEditor;
import org.eclipse.jface.preference.PreferenceStore;
import org.eclipse.jface.util.PropertyChangeEvent;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.junit.Test;

import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport;

public class PreferenceFieldEditorTest {

    private static final String PREFERENCE = "choice";

    @Test
    public void stringChoiceLoadsStoredAndDefaultValuesAndStoresSelectedValue() {
        DecompilerTestSupport.runOnUiThread(() -> {
            Shell shell = new Shell(Display.getDefault());
            try {
                PreferenceStore store = new PreferenceStore();
                store.setDefault(PREFERENCE, "default");
                store.setValue(PREFERENCE, "stored");
                AccessibleStringChoiceFieldEditor editor = new AccessibleStringChoiceFieldEditor(PREFERENCE, "Choice", shell);
                editor.setPreferenceStore(store);
                editor.addItem("first", "default");
                editor.addItem("second", "Visible label", "stored");

                editor.load();
                assertEquals("second", editor.getSelectedKey());
                assertEquals("Visible label", editor.getControl().getText());
                assertEquals(2, editor.getNumberOfControls());

                editor.loadDefault();
                assertEquals("first", editor.getSelectedKey());
                select(editor, 1);
                editor.store();
                assertEquals("stored", store.getString(PREFERENCE));
                editor.adjustForNumColumns(3);
                assertEquals(2, ((GridData) editor.getControl().getLayoutData()).horizontalSpan);
            } finally {
                shell.dispose();
            }
        });
    }

    @Test
    public void stringChoiceSelectionUpdatesValidityAndEmitsOnlyChangedValues() {
        DecompilerTestSupport.runOnUiThread(() -> {
            Shell shell = new Shell(Display.getDefault());
            try {
                PreferenceStore store = new PreferenceStore();
                AccessibleStringChoiceFieldEditor editor = new AccessibleStringChoiceFieldEditor(PREFERENCE, "Choice", shell);
                editor.setPreferenceStore(store);
                editor.addItem("first", "First");
                editor.addItem("second", "Second");
                List<PropertyChangeEvent> events = new ArrayList<>();
                editor.setPropertyChangeListener(events::add);

                assertNull(editor.getSelectedKey());
                assertFalse(editor.isValid());
                select(editor, 0);
                assertTrue(editor.isValid());
                assertEquals(2, events.size());
                assertEquals(FieldEditor.IS_VALID, events.get(0).getProperty());
                assertEquals(FieldEditor.VALUE, events.get(1).getProperty());
                assertEquals("first", events.get(1).getNewValue());

                select(editor, 0);
                assertEquals(2, events.size());
                select(editor, 1);
                assertEquals(3, events.size());
                assertEquals("first", events.get(2).getOldValue());
                assertEquals("second", events.get(2).getNewValue());

                editor.getControl().deselectAll();
                editor.getControl().notifyListeners(SWT.Selection, new Event());
                assertFalse(editor.isValid());
                assertNull(editor.getSelectedKey());
                editor.store();
                assertEquals("", store.getString(PREFERENCE));
            } finally {
                shell.dispose();
            }
        });
    }

    @Test
    public void removingStringChoiceKeepsKeysAndLabelsAligned() {
        DecompilerTestSupport.runOnUiThread(() -> {
            Shell shell = new Shell(Display.getDefault());
            try {
                PreferenceStore store = new PreferenceStore();
                store.setValue(PREFERENCE, "missing");
                AccessibleStringChoiceFieldEditor editor = new AccessibleStringChoiceFieldEditor(PREFERENCE, "Choice", shell);
                editor.setPreferenceStore(store);
                editor.addItem("first", "First");
                editor.addItem("second", "Visible", "actual");

                editor.load();
                assertNull(editor.getSelectedKey());
                editor.loadDefault();
                assertNull(editor.getSelectedKey());
                editor.removeItem("missing");
                assertEquals(2, editor.getControl().getItemCount());
                editor.removeItem("first");
                assertEquals(1, editor.getControl().getItemCount());
                select(editor, 0);
                assertEquals("second", editor.getSelectedKey());
                editor.store();
                assertEquals("actual", store.getString(PREFERENCE));
                editor.setFocus();
            } finally {
                shell.dispose();
            }
        });
    }

    @Test
    public void checkboxPublishesSelectionAndStoresBooleanPreference() {
        DecompilerTestSupport.runOnUiThread(() -> {
            Shell shell = new Shell(Display.getDefault());
            try {
                PreferenceStore store = new PreferenceStore();
                CheckFieldEditor editor = new CheckFieldEditor(PREFERENCE, "Check", shell);
                editor.setPreferenceStore(store);
                editor.load();
                List<PropertyChangeEvent> events = new ArrayList<>();
                editor.setPropertyChangeListener(events::add);

                editor.getChangeControl(shell).setSelection(true);
                editor.handleSelection(shell);
                assertEquals(1, events.size());
                assertEquals(FieldEditor.VALUE, events.get(0).getProperty());
                assertEquals(Boolean.TRUE, events.get(0).getNewValue());
                assertFalse(store.getBoolean(PREFERENCE));
                editor.store();
                assertTrue(store.getBoolean(PREFERENCE));

                editor.getChangeControl(shell).setSelection(false);
                editor.handleSelection(shell);
                editor.store();
                assertFalse(store.getBoolean(PREFERENCE));
            } finally {
                shell.dispose();
            }
        });
    }

    private static final class AccessibleStringChoiceFieldEditor extends StringChoiceFieldEditor {

        private AccessibleStringChoiceFieldEditor(String name, String label, Composite parent) {
            super(name, label, parent);
        }

        @Override
        public String getSelectedKey() {
            return super.getSelectedKey();
        }

        @Override
        public void adjustForNumColumns(int columns) {
            super.adjustForNumColumns(columns);
        }
    }

    private static void select(StringChoiceFieldEditor editor, int index) {
        editor.getControl().select(index);
        editor.getControl().notifyListeners(SWT.Selection, new Event());
    }
}
