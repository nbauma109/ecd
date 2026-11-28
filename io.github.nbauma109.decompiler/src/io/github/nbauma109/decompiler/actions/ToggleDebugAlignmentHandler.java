/*******************************************************************************
 * © 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/

package io.github.nbauma109.decompiler.actions;

import org.eclipse.core.commands.AbstractHandler;
import org.eclipse.core.commands.ExecutionEvent;

import io.github.nbauma109.decompiler.JavaDecompilerPlugin;
import io.github.nbauma109.decompiler.editor.JavaDecompilerClassFileEditor;
import io.github.nbauma109.decompiler.util.UIUtil;

public class ToggleDebugAlignmentHandler extends AbstractHandler {

    @Override
    public Object execute(ExecutionEvent event) {
        JavaDecompilerPlugin.getDefault().toggleTemporaryDebugAlignment();
        JavaDecompilerClassFileEditor editor = UIUtil.getActiveEditor();
        if (editor != null) {
            editor.doSetInput(true);
            editor.showSource();
            editor.refreshSemanticHighlighting();
        }
        return null;
    }
}
