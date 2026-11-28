/*******************************************************************************
 * © 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.debug;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.eclipse.debug.core.model.IValue;
import org.eclipse.debug.ui.IDebugModelPresentation;
import org.eclipse.debug.ui.IDebugModelPresentationExtension;
import org.eclipse.debug.ui.IValueDetailListener;
import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.core.IPackageFragment;
import org.eclipse.jdt.internal.ui.javaeditor.IClassFileEditorInput;
import org.eclipse.jdt.internal.ui.javaeditor.EditorUtility;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.IEditorInput;
import org.junit.Test;

import io.github.nbauma109.decompiler.JavaDecompilerPlugin;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport.BundleJarProjectSetup;

@SuppressWarnings("restriction")
public class BreakpointDecompilerModelPresentationTest {

    @Test
    public void delegatesLabelsEditorSelectionAndAttributesForOrdinaryElements() {
        RecordingPresentation delegate = new RecordingPresentation();
        BreakpointDecompilerModelPresentation presentation = new BreakpointDecompilerModelPresentation(delegate);
        Object element = new Object();
        Display.getDefault().syncExec(() -> {
            assertEquals("ordinary", presentation.getText(element));
            assertNull(presentation.getImage(element));
            assertTrue(presentation.isLabelProperty(element, "label"));
            assertNull(presentation.getEditorInput(element));
            assertEquals("ordinary.editor", presentation.getEditorId(null, element));
            presentation.setAttribute("format", element);
            assertEquals("format", delegate.attribute);
            assertSame(element, delegate.attributeValue);
            presentation.computeDetail(null, null);
            assertTrue(delegate.detailRequested);
            presentation.dispose();
            assertTrue(delegate.disposed);
        });
    }

    @Test
    public void delegatesThreadRequirementOnlyForExtendedPresentations() {
        RecordingPresentation ordinary = new RecordingPresentation();
        assertFalse(new BreakpointDecompilerModelPresentation(ordinary).requiresUIThread(new Object()));
        ExtendedPresentation extended = new ExtendedPresentation();
        BreakpointDecompilerModelPresentation presentation = new BreakpointDecompilerModelPresentation(extended);
        assertTrue(presentation.requiresUIThread(extended));
        assertFalse(presentation.requiresUIThread(ordinary));
    }

    @Test
    public void normalizesNestedBinaryInputToTopLevelDecompilerEditor() throws Exception {
        BundleJarProjectSetup setup = DecompilerTestSupport.createJavaProjectWithBundleJar(
                "io.github.nbauma109.decompiler.tests", "src/test/resources/test-with-field.jar",
                "breakpoint-binary-editor-project");
        try {
            IPackageFragment fragment = setup.jarRoot().getPackageFragment("fixture");
            IClassFile inner = fragment.getClassFile("Outer$Inner.class");
            IClassFile outer = fragment.getClassFile("Outer.class");
            assertTrue(inner.exists());
            Display.getDefault().syncExec(() -> {
                RecordingPresentation delegate = new RecordingPresentation();
                delegate.input = EditorUtility.getEditorInput(inner);
                BreakpointDecompilerModelPresentation presentation = new BreakpointDecompilerModelPresentation(delegate);
                assertEquals(JavaDecompilerPlugin.EDITOR_ID, presentation.getEditorId(delegate.input, inner));
                IEditorInput result = presentation.getEditorInput(inner);
                assertTrue(result instanceof IClassFileEditorInput);
                assertEquals(outer, ((IClassFileEditorInput) result).getClassFile());
            });
        } finally {
            setup.project().delete(true, true, null);
        }
    }

    private static class RecordingPresentation extends LabelProvider implements IDebugModelPresentation {

        private IEditorInput input;
        private String attribute;
        private Object attributeValue;
        private boolean detailRequested;
        private boolean disposed;

        @Override
        public String getText(Object element) {
            return "ordinary";
        }

        @Override
        public boolean isLabelProperty(Object element, String property) {
            return "label".equals(property);
        }

        @Override
        public IEditorInput getEditorInput(Object element) {
            return input;
        }

        @Override
        public String getEditorId(IEditorInput input, Object element) {
            return "ordinary.editor";
        }

        @Override
        public void setAttribute(String name, Object value) {
            attribute = name;
            attributeValue = value;
        }

        @Override
        public void computeDetail(IValue value, IValueDetailListener listener) {
            detailRequested = true;
        }

        @Override
        public void dispose() {
            disposed = true;
            super.dispose();
        }
    }

    private static final class ExtendedPresentation extends RecordingPresentation
            implements IDebugModelPresentationExtension {

        @Override
        public boolean requiresUIThread(Object element) {
            return element == this;
        }
    }
}
