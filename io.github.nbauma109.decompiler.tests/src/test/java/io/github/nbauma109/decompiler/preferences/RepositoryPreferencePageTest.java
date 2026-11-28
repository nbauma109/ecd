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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.jface.preference.PreferenceStore;
import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.junit.Test;

import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport;

import io.github.nbauma109.decompiler.JavaDecompilerPlugin;

public class RepositoryPreferencePageTest {

    private static final String[] REPOSITORY_KEYS = {
            JavaDecompilerPlugin.PUBLIC_REPO_MAVEN_CENTRAL,
            JavaDecompilerPlugin.PUBLIC_REPO_SONATYPE_CENTRAL,
            JavaDecompilerPlugin.PUBLIC_REPO_JITPACK,
            JavaDecompilerPlugin.PUBLIC_REPO_CLOUDERA,
            JavaDecompilerPlugin.PUBLIC_REPO_MAVEN_ALFRESCO,
            JavaDecompilerPlugin.PUBLIC_REPO_APACHE_ORG,
            JavaDecompilerPlugin.PUBLIC_REPO_GRAILS_ORG
    };

    @Test
    public void nexusFieldsLoadAndPersistSettingsWithMaskedPassword() {
        DecompilerTestSupport.runOnUiThread(() -> {
            Shell shell = new Shell(Display.getDefault());
            NexusPreferencePage page = new NexusPreferencePage();
            try {
                PreferenceStore store = new PreferenceStore();
                store.setValue(JavaDecompilerPlugin.NEXUS_URL, "https://repository.example.invalid");
                store.setValue(JavaDecompilerPlugin.NEXUS_USER, "fixture-user");
                store.setValue(JavaDecompilerPlugin.NEXUS_PASSWORD, "fixture-value");
                store.setValue(JavaDecompilerPlugin.NEXUS_BYPASS_PROXY, true);
                page.setPreferenceStore(store);
                page.init(null);
                page.createControl(shell);

                List<Text> fields = controls(page.getControl(), Text.class);
                assertEquals(3, fields.size());
                assertEquals("https://repository.example.invalid", fields.get(0).getText());
                assertEquals("fixture-user", fields.get(1).getText());
                assertEquals("fixture-value", fields.get(2).getText());
                assertEquals('*', fields.get(2).getEchoChar());
                Button bypass = checkboxes(page.getControl()).get(0);
                assertTrue(bypass.getSelection());

                fields.get(0).setText("https://other.example.invalid");
                fields.get(1).setText("changed-user");
                fields.get(2).setText("changed-value");
                select(bypass, false);
                assertTrue(page.performOk());
                assertEquals("https://other.example.invalid", store.getString(JavaDecompilerPlugin.NEXUS_URL));
                assertEquals("changed-user", store.getString(JavaDecompilerPlugin.NEXUS_USER));
                assertEquals("changed-value", store.getString(JavaDecompilerPlugin.NEXUS_PASSWORD));
                assertFalse(store.getBoolean(JavaDecompilerPlugin.NEXUS_BYPASS_PROXY));
            } finally {
                page.dispose();
                shell.dispose();
            }
        });
    }

    @Test
    public void publicRepositoryCheckboxesPersistIndependentPreferences() {
        DecompilerTestSupport.runOnUiThread(() -> {
            Shell shell = new Shell(Display.getDefault());
            PublicRepositoriesPreferencePage page = new PublicRepositoriesPreferencePage();
            try {
                PreferenceStore store = new PreferenceStore();
                for (String key : REPOSITORY_KEYS) {
                    store.setValue(key, true);
                }
                page.setPreferenceStore(store);
                page.init(null);
                page.createControl(shell);
                List<Button> buttons = checkboxes(page.getControl());
                assertEquals(REPOSITORY_KEYS.length, buttons.size());
                for (int index = 0; index < buttons.size(); index++) {
                    Button button = buttons.get(index);
                    assertTrue(button.getSelection());
                    select(button, index % 2 == 0);
                }
                assertTrue(page.performOk());
                for (int index = 0; index < REPOSITORY_KEYS.length; index++) {
                    assertEquals(index % 2 == 0, store.getBoolean(REPOSITORY_KEYS[index]));
                }
            } finally {
                page.dispose();
                shell.dispose();
            }
        });
    }

    private static List<Button> checkboxes(Control parent) {
        List<Button> result = new ArrayList<>();
        for (Button button : controls(parent, Button.class)) {
            if ((button.getStyle() & SWT.CHECK) != 0) {
                result.add(button);
            }
        }
        return result;
    }

    private static void select(Button button, boolean selected) {
        button.setSelection(selected);
        button.notifyListeners(SWT.Selection, new Event());
    }

    private static <T extends Control> List<T> controls(Control parent, Class<T> type) {
        assertNotNull(parent);
        List<T> result = new ArrayList<>();
        collect(parent, type, result);
        return result;
    }

    private static <T extends Control> void collect(Control control, Class<T> type, List<T> result) {
        if (type.isInstance(control)) {
            result.add(type.cast(control));
        }
        if (control instanceof Composite composite) {
            for (Control child : composite.getChildren()) {
                collect(child, type, result);
            }
        }
    }
}
