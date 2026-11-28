/*******************************************************************************
 * © 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.debug;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;

import org.eclipse.debug.core.DebugPlugin;
import org.eclipse.debug.core.ILaunchConfiguration;
import org.eclipse.debug.core.ILaunchManager;
import org.eclipse.debug.core.Launch;
import org.eclipse.debug.core.model.ISourceLocator;
import org.eclipse.debug.core.model.IStackFrame;
import org.eclipse.debug.core.sourcelookup.ISourceContainer;
import org.eclipse.debug.core.sourcelookup.ISourceContainerType;
import org.eclipse.debug.core.sourcelookup.ISourceLookupDirector;
import org.eclipse.debug.core.sourcelookup.ISourceLookupParticipant;
import org.eclipse.debug.core.sourcelookup.ISourcePathComputer;
import org.eclipse.debug.ui.ISourcePresentation;
import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.core.IPackageFragment;
import org.eclipse.jdt.internal.ui.javaeditor.IClassFileEditorInput;
import org.eclipse.jface.preference.IPreferenceStore;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.part.FileEditorInput;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import io.github.nbauma109.decompiler.JavaDecompilerPlugin;
import io.github.nbauma109.decompiler.editor.DecompilerType;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport;
import io.github.nbauma109.decompiler.testutil.DecompilerTestSupport.BundleJarProjectSetup;

@SuppressWarnings("restriction")
public class DecompilerSourceLookupDirectorTest {

    @Rule
    public TemporaryFolder directory = new TemporaryFolder();

    @Test
    public void launchBridgeWrapsNewSourceLookupDirectorOnlyOnce() {
        DecompilerSourceLookupBridge.install();
        ILaunchManager manager = DebugPlugin.getDefault().getLaunchManager();
        RecordingDirector delegate = new RecordingDirector();
        Object source = new Object();
        delegate.source = source;
        Launch launch = new Launch(null, ILaunchManager.DEBUG_MODE, delegate);
        try {
            manager.addLaunch(launch);
            ISourceLocator locator = launch.getSourceLocator();
            assertTrue(locator instanceof DecompilerSourceLookupDirector);
            assertSame(source, ((DecompilerSourceLookupDirector) locator).getSourceElement(new Object()));
            DecompilerSourceLookupBridge.install();
            assertSame(locator, launch.getSourceLocator());
        } finally {
            manager.removeLaunch(launch);
        }
    }

    @Test
    public void launchBridgePreservesMissingAndAlreadyWrappedLocators() {
        DecompilerSourceLookupBridge.install();
        ILaunchManager manager = DebugPlugin.getDefault().getLaunchManager();
        DecompilerSourceLookupDirector wrapped = new DecompilerSourceLookupDirector(new RecordingDirector());
        Launch withoutLocator = new Launch(null, ILaunchManager.DEBUG_MODE, null);
        Launch withLocator = new Launch(null, ILaunchManager.DEBUG_MODE, wrapped);
        try {
            manager.addLaunch(withoutLocator);
            manager.addLaunch(withLocator);
            assertNull(withoutLocator.getSourceLocator());
            assertSame(wrapped, withLocator.getSourceLocator());
        } finally {
            manager.removeLaunch(withLocator);
            manager.removeLaunch(withoutLocator);
        }
    }

    @Test
    public void preservesRealSourceFromEachDelegateLookup() throws Exception {
        RecordingDirector delegate = new RecordingDirector();
        DecompilerSourceLookupDirector director = new DecompilerSourceLookupDirector(delegate);
        Object source = new Object();
        delegate.source = source;
        delegate.sources = new Object[] { null, source };

        assertSame(source, director.getSourceElement(new Object()));
        assertSame(source, director.getSourceElement((IStackFrame) null));
        assertArrayEquals(delegate.sources, director.findSourceElements(new Object()));
    }

    @Test
    public void keepsUnresolvedResultsWhenNoBinaryCanBeFound() throws Exception {
        RecordingDirector delegate = new RecordingDirector();
        DecompilerSourceLookupDirector director = new DecompilerSourceLookupDirector(delegate);

        assertNull(director.getSourceElement(new Object()));
        assertNull(director.getSourceElement((IStackFrame) null));
        assertNull(director.findSourceElements(new Object()));
        delegate.sources = new Object[0];
        assertArrayEquals(delegate.sources, director.findSourceElements(new Object()));
        delegate.sources = new Object[] { null };
        assertArrayEquals(delegate.sources, director.findSourceElements(new Object()));
    }

    @Test
    public void preservesDelegateEditorChoiceForOrdinarySource() {
        RecordingDirector delegate = new RecordingDirector();
        DecompilerSourceLookupDirector director = new DecompilerSourceLookupDirector(delegate);
        Object source = new Object();

        assertEquals("ordinary.editor", director.getEditorId(null, source));
        assertSame(source, delegate.editorSource);
    }

    @Test
    public void forwardsSourceLookupConfigurationAndLifecycle() throws Exception {
        RecordingDirector delegate = new RecordingDirector();
        DecompilerSourceLookupDirector director = new DecompilerSourceLookupDirector(delegate);
        ISourceContainer[] containers = new ISourceContainer[0];
        ISourceLookupParticipant[] participants = new ISourceLookupParticipant[0];
        Object element = new Object();

        assertEquals("recording", director.getId());
        assertNull(director.getLaunchConfiguration());
        director.setFindDuplicates(true);
        assertTrue(director.isFindDuplicates());
        director.setFindDuplicates(false);
        assertFalse(director.isFindDuplicates());
        director.setSourceContainers(containers);
        assertSame(containers, director.getSourceContainers());
        director.addParticipants(participants);
        assertSame(participants, director.getParticipants());
        director.removeParticipants(participants);
        assertEquals(0, director.getParticipants().length);
        director.initializeParticipants();
        assertTrue(delegate.participantsInitialized);
        director.setSourcePathComputer(null);
        assertNull(director.getSourcePathComputer());
        assertTrue(director.supportsSourceContainerType(null));
        director.clearSourceElements(element);
        assertSame(element, delegate.clearedElement);
        director.initializeDefaults(null);
        assertTrue(delegate.defaultsInitialized);
        director.initializeFromMemento("first");
        assertEquals("first", director.getMemento());
        director.initializeFromMemento("second", null);
        assertEquals("second", director.getMemento());
        director.dispose();
        assertTrue(delegate.disposed);
    }

    @Test
    public void choosesTopLevelDecompilerInputForBinaryWithoutAttachedSource() throws Exception {
        BundleJarProjectSetup setup = isolatedProject("debug-lookup-editor-input-project");
        try {
            IPackageFragment fragment = setup.jarRoot().getPackageFragment("fixture");
            IClassFile outer = fragment.getClassFile("Outer.class");
            IClassFile inner = fragment.getClassFile("Outer$Inner.class");
            assertTrue(inner.exists());
            assertFalse(ClassFileResolver.hasAttachedSource(inner));
            RecordingDirector delegate = new RecordingDirector();
            DecompilerSourceLookupDirector director = new DecompilerSourceLookupDirector(delegate);
            DecompilerTestSupport.runOnUiThread(() -> {
                assertEquals(JavaDecompilerPlugin.EDITOR_ID, director.getEditorId(null, inner));
                IEditorInput input = director.getEditorInput(inner);
                assertNotNull(input);
                assertTrue(input instanceof IClassFileEditorInput);
                assertEquals(outer, ((IClassFileEditorInput) input).getClassFile());
            });
        } finally {
            setup.project().delete(true, true, null);
        }
    }

    @Test
    public void sourceLookupDecompilesBinaryAndReturnsTopLevelEditorInput() throws Exception {
        BundleJarProjectSetup setup = isolatedProject("debug-lookup-decompilation-project");
        IPreferenceStore preferences = JavaDecompilerPlugin.getDefault().getPreferenceStore();
        String originalType = preferences.getString(JavaDecompilerPlugin.DECOMPILER_TYPE);
        boolean originalAttach = preferences.getBoolean(JavaDecompilerPlugin.ATTACH_SOURCE);
        boolean originalIgnore = preferences.getBoolean(JavaDecompilerPlugin.IGNORE_EXISTING);
        try {
            preferences.setValue(JavaDecompilerPlugin.DECOMPILER_TYPE, DecompilerType.getDefault());
            preferences.setValue(JavaDecompilerPlugin.ATTACH_SOURCE, false);
            preferences.setValue(JavaDecompilerPlugin.IGNORE_EXISTING, true);
            IPackageFragment fragment = setup.jarRoot().getPackageFragment("fixture");
            IClassFile outer = fragment.getClassFile("Outer.class");
            IClassFile inner = fragment.getClassFile("Outer$Inner.class");
            assertFalse(ClassFileResolver.hasAttachedSource(outer));
            assertFalse(ClassFileResolver.hasRealSource(outer));
            RecordingDirector delegate = new RecordingDirector();
            delegate.source = inner;
            DecompilerSourceLookupDirector director = new DecompilerSourceLookupDirector(delegate);
            Object request = new Object();

            DecompilerTestSupport.runOnUiThread(() -> {
                Object source = director.getSourceElement(request);
                assertNotNull(source);
                assertSame(request, delegate.clearedElement);
                assertTrue(DecompileBufferPopulator.wasDecompiled(inner));
                assertEquals(JavaDecompilerPlugin.EDITOR_ID, director.getEditorId(null, source));
                IEditorInput input = director.getEditorInput(source);
                assertTrue(input instanceof IClassFileEditorInput);
                assertEquals(outer, ((IClassFileEditorInput) input).getClassFile());
            });
            assertTrue(outer.getSource().contains("class Outer"));
        } finally {
            preferences.setValue(JavaDecompilerPlugin.DECOMPILER_TYPE, originalType);
            preferences.setValue(JavaDecompilerPlugin.ATTACH_SOURCE, originalAttach);
            preferences.setValue(JavaDecompilerPlugin.IGNORE_EXISTING, originalIgnore);
            setup.project().delete(true, true, null);
        }
    }

    private BundleJarProjectSetup isolatedProject(String name) throws Exception {
        File fixture = DecompilerTestSupport.resolveBundleEntryAsFile(
                "io.github.nbauma109.decompiler.tests", "src/test/resources/test-with-field.jar");
        // We use a separate archive so Eclipse cannot reuse another test's source attachment.
        File isolatedJar = new File(directory.getRoot(), name + ".jar");
        Files.copy(fixture.toPath(), isolatedJar.toPath());
        return DecompilerTestSupport.createJavaProjectWithJar(isolatedJar, name);
    }

    @Test
    public void preservesDelegateEditorInputForSourceFile() throws Exception {
        BundleJarProjectSetup setup = DecompilerTestSupport.createJavaProjectWithBundleJar(
                "io.github.nbauma109.decompiler.tests", "src/test/resources/test.jar",
                "debug-lookup-delegate-input-project");
        try {
            RecordingDirector delegate = new RecordingDirector();
            delegate.editorInput = new FileEditorInput(setup.project().getFile("Example.java"));
            DecompilerSourceLookupDirector director = new DecompilerSourceLookupDirector(delegate);
            Object source = new Object();
            assertSame(delegate.editorInput, director.getEditorInput(source));
            assertSame(source, delegate.editorSource);
        } finally {
            setup.project().delete(true, true, null);
        }
    }

    private static final class RecordingDirector implements ISourceLookupDirector, ISourcePresentation {

        private Object source;
        private Object[] sources;
        private Object editorSource;
        private IEditorInput editorInput;
        private Object clearedElement;
        private boolean findDuplicates;
        private boolean participantsInitialized;
        private boolean defaultsInitialized;
        private boolean disposed;
        private String memento;
        private ISourceContainer[] containers;
        private ISourceLookupParticipant[] participants;
        private ISourcePathComputer computer;

        @Override
        public Object getSourceElement(IStackFrame frame) {
            return source;
        }

        @Override
        public Object getSourceElement(Object element) {
            return source;
        }

        @Override
        public Object[] findSourceElements(Object object) {
            return sources;
        }

        @Override
        public IEditorInput getEditorInput(Object element) {
            editorSource = element;
            return editorInput;
        }

        @Override
        public String getEditorId(IEditorInput input, Object element) {
            editorSource = element;
            return "ordinary.editor";
        }

        @Override
        public void addParticipants(ISourceLookupParticipant[] values) {
            participants = values;
        }

        @Override
        public void removeParticipants(ISourceLookupParticipant[] values) {
            participants = new ISourceLookupParticipant[0];
        }

        @Override
        public void clearSourceElements(Object element) {
            clearedElement = element;
        }

        @Override
        public String getId() {
            return "recording";
        }

        @Override
        public ILaunchConfiguration getLaunchConfiguration() {
            return null;
        }

        @Override
        public ISourceLookupParticipant[] getParticipants() {
            return participants;
        }

        @Override
        public ISourceContainer[] getSourceContainers() {
            return containers;
        }

        @Override
        public ISourcePathComputer getSourcePathComputer() {
            return computer;
        }

        @Override
        public void initializeParticipants() {
            participantsInitialized = true;
        }

        @Override
        public boolean isFindDuplicates() {
            return findDuplicates;
        }

        @Override
        public void setFindDuplicates(boolean value) {
            findDuplicates = value;
        }

        @Override
        public void setSourceContainers(ISourceContainer[] values) {
            containers = values;
        }

        @Override
        public void setSourcePathComputer(ISourcePathComputer value) {
            computer = value;
        }

        @Override
        public boolean supportsSourceContainerType(ISourceContainerType type) {
            return true;
        }

        @Override
        public String getMemento() {
            return memento;
        }

        @Override
        public void initializeDefaults(ILaunchConfiguration configuration) {
            defaultsInitialized = true;
        }

        @Override
        public void initializeFromMemento(String value) {
            memento = value;
        }

        @Override
        public void initializeFromMemento(String value, ILaunchConfiguration configuration) {
            memento = value;
        }

        @Override
        public void dispose() {
            disposed = true;
        }
    }
}
