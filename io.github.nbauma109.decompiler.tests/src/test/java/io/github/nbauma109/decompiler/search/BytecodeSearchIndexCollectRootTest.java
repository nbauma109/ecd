/*******************************************************************************
 * © 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Path;
import org.eclipse.jdt.core.IClasspathEntry;
import org.eclipse.jdt.core.IPackageFragmentRoot;
import org.eclipse.jdt.core.JavaCore;
import org.eclipse.jdt.core.JavaModelException;
import org.eclipse.jdt.launching.JavaRuntime;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * A library is indexed only if no source is attached to it: whether one is, at the time the integration tests
 * collect the roots of the workspace, depends on the source attachment which runs in the background, so the
 * two cases are driven here with a root of which the answer is fixed.
 */
public class BytecodeSearchIndexCollectRootTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void libraryWithoutSourceIsACandidate() throws Exception {
        IPackageFragmentRoot root = binaryArchive(folder.newFile("lib.jar"), null);

        Map<?, IPackageFragmentRoot> candidates = collect(root);

        assertEquals(1, candidates.size());
        assertSame(root, candidates.values().iterator().next());
    }

    @Test
    public void libraryWithSourceIsNotACandidate() throws Exception {
        IPackageFragmentRoot root = binaryArchive(folder.newFile("lib-with-source.jar"), new Path("/sources/lib-sources.jar"));

        Map<?, IPackageFragmentRoot> candidates = collect(root);

        assertTrue("a library which has its source needs no indexing of its bytecode", candidates.isEmpty());
    }

    @Test
    public void sourceRootIsNotACandidate() throws Exception {
        IPackageFragmentRoot root = root(folder.newFile("src.jar"), Map.of("getKind", () -> IPackageFragmentRoot.K_SOURCE));

        assertTrue(collect(root).isEmpty());
    }

    @Test
    public void classFolderIsNotACandidate() throws Exception {
        IPackageFragmentRoot root = root(folder.newFile("classes.jar"), Map.of("isArchive", () -> false));

        assertTrue(collect(root).isEmpty());
    }

    @Test
    public void libraryOfTheJreContainerIsNotACandidate() throws Exception {
        IClasspathEntry jre = JavaCore.newContainerEntry(new Path(JavaRuntime.JRE_CONTAINER));

        assertTrue(collect(root(folder.newFile("raw.jar"), Map.of("getRawClasspathEntry", () -> jre))).isEmpty());
        assertTrue(collect(root(folder.newFile("resolved.jar"), Map.of("getResolvedClasspathEntry", () -> jre)))
                .isEmpty());
    }

    @Test
    public void libraryOfWhichTheClasspathEntryCannotBeReadIsACandidate() throws Exception {
        IPackageFragmentRoot root = root(folder.newFile("unreadable.jar"), Map.of("getRawClasspathEntry",
                () -> new JavaModelException(new IOException("unreadable"), IStatus.ERROR)));

        assertEquals(1, collect(root).size());
    }

    @SuppressWarnings("unchecked")
    private static Map<?, IPackageFragmentRoot> collect(IPackageFragmentRoot root) throws Exception {
        Method collectRoot = BytecodeSearchIndex.class.getDeclaredMethod("collectRoot", IPackageFragmentRoot.class, Map.class);
        collectRoot.setAccessible(true);
        Map<Object, IPackageFragmentRoot> candidates = new LinkedHashMap<>();
        collectRoot.invoke(null, root, candidates);
        return candidates;
    }

    /** A root of a binary archive, outside of any JRE container, whose source attachment is the given path. */
    private static IPackageFragmentRoot binaryArchive(File archive, IPath sourceAttachment) throws IOException {
        Map<String, Supplier<Object>> answers = sourceAttachment == null ? Map.of()
                : Map.of("getSourceAttachmentPath", () -> sourceAttachment);
        return root(archive, answers);
    }

    /**
     * A root of a binary archive without source, outside of any JRE container, except for the methods of which
     * the answer is given: a {@link Throwable} answer is thrown.
     */
    private static IPackageFragmentRoot root(File archive, Map<String, Supplier<Object>> answers) throws IOException {
        IPath archivePath = new Path(archive.getCanonicalPath());
        return (IPackageFragmentRoot) Proxy.newProxyInstance(IPackageFragmentRoot.class.getClassLoader(),
                new Class<?>[] { IPackageFragmentRoot.class }, (proxy, method, args) -> {
                    Supplier<Object> answer = answers.get(method.getName());
                    if (answer != null) {
                        Object value = answer.get();
                        if (value instanceof Throwable failure) {
                            throw failure;
                        }
                        return value;
                    }
                    switch (method.getName()) {
                    case "getKind":
                        return IPackageFragmentRoot.K_BINARY;
                    case "isArchive":
                        return true;
                    case "getPath":
                        return archivePath;
                    case "getHandleIdentifier":
                        return "=project/" + archive.getName();
                    case "getSourceAttachmentPath":
                    case "getResource":
                    case "getRawClasspathEntry":
                    case "getResolvedClasspathEntry":
                        return null; // not a workspace resource, and no classpath container such as the JRE
                    case "equals":
                        return proxy == args[0];
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    case "toString":
                        return "root of " + archive.getName();
                    default:
                        throw new UnsupportedOperationException(method.getName());
                    }
                });
    }
}
