/*******************************************************************************
 * © 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.source.attach.finder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import io.github.nbauma109.decompiler.source.attach.utils.SourceConstants;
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
    public void findsSourcesFromEmbeddedCoordinatesAndPersistsValidatedDownload() {
        ScriptedFinder finder = new ScriptedFinder(HashUtils.sha1Hash(binary) + "\n");
        assertSource(finder, binary, HashUtils.sha1Hash(binary));
        assertEquals(List.of(ARTIFACT_URL + ".jar.sha1", ARTIFACT_URL + "-sources.jar"), finder.requests);
        assertEquals(HashUtils.sha1Hash(sources), HashUtils.sha1Hash(destination));
        assertFalse(finder.temporary.exists());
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
        assertFalse(destination.exists());
        assertFalse(finder.temporary.exists());
    }

    @Test
    public void reusesValidatedLocalSources() throws IOException {
        Files.createDirectories(destination.toPath().getParent());
        Files.copy(sources.toPath(), destination.toPath());
        ScriptedFinder finder = new ScriptedFinder(HashUtils.sha1Hash(binary));
        assertSource(finder, binary, "");
        assertEquals(List.of(ARTIFACT_URL + ".jar.sha1"), finder.requests);
        assertNull(finder.temporary);
    }

    @Test
    public void replacesUnrelatedLocalSources() throws IOException {
        Files.createDirectories(destination.toPath().getParent());
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(destination.toPath()))) {
            entry(out, "unrelated/Other.java", "package unrelated; class Other {}");
        }
        ScriptedFinder finder = new ScriptedFinder(HashUtils.sha1Hash(binary));
        assertSource(finder, binary, HashUtils.sha1Hash(binary));
        assertEquals(HashUtils.sha1Hash(sources), HashUtils.sha1Hash(destination));
        assertFalse(finder.temporary.exists());
    }

    @Test
    public void retainsValidatedTemporaryDownloadWhenNoMavenTargetIsAvailable() {
        ScriptedFinder finder = new ScriptedFinder(HashUtils.sha1Hash(binary));
        finder.noDestination = true;
        List<SourceFileResult> results = new ArrayList<>();
        finder.find(binary.getAbsolutePath(), HashUtils.sha1Hash(binary), results);
        assertEquals(1, results.size());
        assertEquals(finder.temporary.getAbsolutePath(), results.get(0).getSource());
        assertEquals("library-1-sources.jar", results.get(0).getSuggestedSourceFileName());
        assertTrue(finder.temporary.isFile());
        assertFalse(destination.exists());
    }

    @Test
    public void handlesUnavailableOrFailedDownloads() {
        ScriptedFinder unavailable = new ScriptedFinder(HashUtils.sha1Hash(binary));
        unavailable.noDownload = true;
        assertNoSource(unavailable, binary);
        assertEquals(List.of(ARTIFACT_URL + ".jar.sha1", ARTIFACT_URL + "-sources.jar"), unavailable.requests);

        ScriptedFinder failed = new ScriptedFinder(HashUtils.sha1Hash(binary));
        failed.downloadFailure = true;
        assertNoSource(failed, binary);
        assertEquals(unavailable.requests, failed.requests);
    }

    @Test
    public void cancellationDuringLookupOrDownloadDoesNotPublishSources() {
        ScriptedFinder duringLookup = new ScriptedFinder(HashUtils.sha1Hash(binary));
        duringLookup.cancelDuringLookup = true;
        assertNoSource(duringLookup, binary);
        assertEquals(List.of(ARTIFACT_URL + ".jar.sha1"), duringLookup.requests);

        ScriptedFinder duringDownload = new ScriptedFinder(HashUtils.sha1Hash(binary));
        duringDownload.cancelDuringDownload = true;
        assertNoSource(duringDownload, binary);
        assertFalse(duringDownload.temporary.exists());
        assertFalse(destination.exists());
    }

    @Test
    public void ignoresMissingFilesExistingResultsAndInvalidArchives() throws IOException {
        ScriptedFinder finder = new ScriptedFinder(HashUtils.sha1Hash(binary));
        List<SourceFileResult> results = new ArrayList<>();
        finder.find(new File(localRepo, "missing.jar").getAbsolutePath(), null, results);
        finder.find(localRepo.getAbsolutePath(), null, results);
        assertTrue(results.isEmpty());

        SourceFileResult existing = new SourceFileResult(finder, binary.getAbsolutePath(), sources, sources, 100);
        results.add(existing);
        finder.find(binary.getAbsolutePath(), null, results);
        assertEquals(List.of(existing), results);

        File invalid = directory.newFile("invalid.jar");
        assertNoSource(finder, invalid);
        assertTrue(finder.requests.isEmpty());
    }

    @Test
    public void rejectsInvalidLocalRepositoryLayoutsAndChecksums() throws IOException {
        ScriptedFinder finder = new ScriptedFinder(HashUtils.sha1Hash(binary));
        File tooShallow = new File(localRepo, "library-1.jar");
        writeBinary(tooShallow, null);
        assertNoSource(finder, tooShallow);

        File classified = new File(localRepo, "fixture/library/1/library-1-tests.jar");
        Files.createDirectories(classified.toPath().getParent());
        writeBinary(classified, null);
        assertNoSource(finder, classified);

        List<SourceFileResult> results = new ArrayList<>();
        finder.find(binary.getAbsolutePath(), "invalid", results);
        assertTrue(results.isEmpty());
        assertTrue(finder.requests.isEmpty());
    }

    @Test
    public void usesDefaultMavenRepositoryAndDownloadsLocalUrlThroughDownloader() throws IOException {
        DefaultFinder finder = new DefaultFinder();
        assertEquals(SourceConstants.USER_M2_REPO_DIR, finder.localRepository());
        File downloaded = finder.downloadFrom(sources.toURI().toString());
        assertNotNull(downloaded);
        try {
            assertEquals(HashUtils.sha1Hash(sources), HashUtils.sha1Hash(downloaded));
        } finally {
            Files.deleteIfExists(downloaded.toPath());
        }
    }

    @Test
    public void refusesInvalidGroupArtifactAndVersionSegments() throws IOException {
        for (String invalidGroup : List.of("fixture..nested", ".fixture", "fixture.", "fixture/" + "a".repeat(10000))) {
            writeBinary(binary, invalidGroup);
            ScriptedFinder finder = new ScriptedFinder(HashUtils.sha1Hash(binary));
            assertNoSource(finder, binary);
            assertTrue(finder.requests.isEmpty());
        }
        writeBinary(binary, "fixture", "../library", "1");
        ScriptedFinder badArtifact = new ScriptedFinder(HashUtils.sha1Hash(binary));
        assertNoSource(badArtifact, binary);
        assertTrue(badArtifact.requests.isEmpty());

        writeBinary(binary, "fixture", "library", "1..2");
        ScriptedFinder badVersion = new ScriptedFinder(HashUtils.sha1Hash(binary));
        assertNoSource(badVersion, binary);
        assertTrue(badVersion.requests.isEmpty());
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
        writeBinary(file, groupId, "library", "1");
    }

    private void writeBinary(File file, String groupId, String artifactId, String version) throws IOException {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(file.toPath()))) {
            entry(out, "fixture/Example.class", "bytecode");
            if (groupId != null) {
                entry(out, "META-INF/maven/fixture/library/pom.properties",
                        "groupId=" + groupId + "\nartifactId=" + artifactId + "\nversion=" + version + "\n");
            }
        }
    }

    private static void entry(JarOutputStream out, String name, String content) throws IOException {
        out.putNextEntry(new JarEntry(name));
        out.write(content.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }

    // The test bundle and the production bundle have different OSGi class loaders.
    // Access protected extension points from a subclass, not via package access.
    private static final class DefaultFinder extends AlfrescoSourceCodeFinder {

        private File localRepository() {
            return getLocalMavenRepository();
        }

        private File downloadFrom(String url) throws IOException {
            return download(url);
        }
    }

    private final class ScriptedFinder extends AlfrescoSourceCodeFinder {

        private final String checksum;
        private final List<String> requests = new ArrayList<>();
        private File temporary;
        private boolean noDestination;
        private boolean noDownload;
        private boolean downloadFailure;
        private boolean cancelDuringLookup;
        private boolean cancelDuringDownload;

        private ScriptedFinder(String checksum) {
            this.checksum = checksum;
        }

        @Override
        protected String getString(URL url) {
            requests.add(url.toString());
            if (cancelDuringLookup) {
                cancel();
            }
            return checksum;
        }

        @Override
        protected File download(String url) throws IOException {
            requests.add(url);
            if (downloadFailure) {
                throw new IOException("Simulated download failure");
            }
            if (noDownload) {
                return null;
            }
            temporary = directory.newFile();
            Files.copy(sources.toPath(), temporary.toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (cancelDuringDownload) {
                cancel();
            }
            return temporary;
        }

        @Override
        protected File getLocalMavenRepository() {
            return localRepo;
        }

        @Override
        protected File getMavenRepoSourceFile(GAV gav) {
            return noDestination ? null : destination;
        }
    }
}
