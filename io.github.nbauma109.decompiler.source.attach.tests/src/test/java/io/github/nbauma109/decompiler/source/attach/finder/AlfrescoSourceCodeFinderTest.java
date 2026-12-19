/*******************************************************************************
 * © 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.source.attach.finder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import io.github.nbauma109.decompiler.util.HashUtils;

public class AlfrescoSourceCodeFinderTest {

    private static final String ARTIFACT_URL = AlfrescoSourceCodeFinder.BASE_URL + "fixture/library/1/library-1";

    @Rule
    public TemporaryFolder directory = new TemporaryFolder();

    private File binary;
    private File sources;
    private File localRepo;
    private File destination;

    @Before
    public void setUp() throws IOException {
        binary = directory.newFile("library.jar");
        sources = directory.newFile("library-sources.jar");
        localRepo = directory.newFolder("maven");
        destination = new File(localRepo, "fixture/library/1/library-1-sources.jar");
        writeBinary(binary, "fixture");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(sources.toPath()))) {
            entry(out, "fixture/Example.java", "package fixture; class Example {}");
        }
    }

    @Test
    public void findsSourcesFromEmbeddedCoordinatesAndPersistsValidatedDownload() throws IOException {
        ScriptedFinder finder = new ScriptedFinder(HashUtils.sha1Hash(binary) + "\n");
        assertSource(finder, binary, HashUtils.sha1Hash(binary));
        assertEquals(List.of(ARTIFACT_URL + ".jar.sha1", ARTIFACT_URL + "-sources.jar"), finder.requests);
        assertEquals(HashUtils.sha1Hash(sources), HashUtils.sha1Hash(destination));
        assertTrue(!finder.temporary.exists());
    }

    @Test
    public void recoversCoordinatesFromLocalRepositoryWhenPomPropertiesAreAbsent() throws IOException {
        File localBinary = new File(localRepo, "fixture/library/1/library-1.jar");
        Files.createDirectories(localBinary.toPath().getParent());
        writeBinary(localBinary, null);
        ScriptedFinder finder = new ScriptedFinder(HashUtils.sha1Hash(localBinary));
        assertSource(finder, localBinary, null);
    }

    @Test
    public void doesNotDownloadSourcesForMismatchedOrMissingChecksum() {
        for (String checksum : List.of("0".repeat(40), "", "<html>Not found</html>")) {
            ScriptedFinder finder = new ScriptedFinder(checksum);
            assertNoSource(finder, binary);
            assertEquals(List.of(ARTIFACT_URL + ".jar.sha1"), finder.requests);
        }
    }

    @Test
    public void rejectsUnknownCoordinatesAndCancellation() throws IOException {
        writeBinary(binary, null);
        ScriptedFinder finder = new ScriptedFinder(HashUtils.sha1Hash(binary));
        assertNoSource(finder, binary);
        assertTrue(finder.requests.isEmpty());
        writeBinary(binary, "fixture");
        finder.cancel();
        assertNoSource(finder, binary);
        assertTrue(finder.requests.isEmpty());
    }

    @Test
    public void refusesUnsafeCoordinatesBeforeRequestingRemoteFiles() throws IOException {
        writeBinary(binary, "fixture/../private");
        ScriptedFinder finder = new ScriptedFinder(HashUtils.sha1Hash(binary));
        assertNoSource(finder, binary);
        assertTrue(finder.requests.isEmpty());
    }

    @Test
    public void rejectsInvalidSourcesWithoutPersistingThem() throws IOException {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(sources.toPath()))) {
            entry(out, "unrelated/Other.java", "package unrelated; class Other {}");
        }
        ScriptedFinder finder = new ScriptedFinder(HashUtils.sha1Hash(binary));
        assertNoSource(finder, binary);
        assertTrue(!destination.exists());
        assertTrue(!finder.temporary.exists());
    }

    private void assertSource(ScriptedFinder finder, File file, String checksum) {
        List<SourceFileResult> results = new ArrayList<>();
        finder.find(file.getAbsolutePath(), checksum, results);
        assertEquals(1, results.size());
        assertEquals(destination.getAbsolutePath(), results.get(0).getSource());
        assertEquals(ARTIFACT_URL + "-sources.jar", finder.getDownloadUrl());
    }

    private void assertNoSource(ScriptedFinder finder, File file) {
        List<SourceFileResult> results = new ArrayList<>();
        finder.find(file.getAbsolutePath(), HashUtils.sha1Hash(file), results);
        assertTrue(results.isEmpty());
        assertNull(finder.getDownloadUrl());
    }

    private void writeBinary(File file, String groupId) throws IOException {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(file.toPath()))) {
            entry(out, "fixture/Example.class", "bytecode");
            if (groupId != null) {
                entry(out, "META-INF/maven/fixture/library/pom.properties",
                        "groupId=" + groupId + "\nartifactId=library\nversion=1\n");
            }
        }
    }

    private static void entry(JarOutputStream out, String name, String content) throws IOException {
        out.putNextEntry(new JarEntry(name));
        out.write(content.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }

    private final class ScriptedFinder extends AlfrescoSourceCodeFinder {

        private final String checksum;
        private final List<String> requests = new ArrayList<>();
        private File temporary;

        private ScriptedFinder(String checksum) {
            this.checksum = checksum;
        }

        @Override
        protected String getString(URL url) {
            requests.add(url.toString());
            return checksum;
        }

        @Override
        protected File download(String url) throws IOException {
            requests.add(url);
            temporary = directory.newFile();
            Files.copy(sources.toPath(), temporary.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return temporary;
        }

        @Override
        protected File getLocalMavenRepository() {
            return localRepo;
        }

        @Override
        protected File getMavenRepoSourceFile(GAV gav) {
            return destination;
        }
    }
}
