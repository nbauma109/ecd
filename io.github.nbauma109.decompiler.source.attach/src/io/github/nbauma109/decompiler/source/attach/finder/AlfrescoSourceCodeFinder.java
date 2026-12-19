/*******************************************************************************
 * © 2026 Nicolas Baumann (@nbauma109)
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * https://www.eclipse.org/legal/epl-v10.html
 *******************************************************************************/
package io.github.nbauma109.decompiler.source.attach.finder;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import io.github.nbauma109.decompiler.source.attach.utils.SourceAttachUtil;
import io.github.nbauma109.decompiler.source.attach.utils.SourceConstants;
import io.github.nbauma109.decompiler.source.attach.utils.UrlDownloader;
import io.github.nbauma109.decompiler.util.HashUtils;
import io.github.nbauma109.decompiler.util.Logger;

/**
 * Alfresco publishes Maven artifacts on Cloudsmith. Use the public Maven endpoint
 * and verify the binary checksum rather than depend on the legacy Nexus search API.
 */
public class AlfrescoSourceCodeFinder extends AbstractSourceCodeFinder {

    static final String BASE_URL = "https://artifacts.hyland.dev/public/alfresco-public/maven/";

    private volatile boolean canceled;

    @Override
    public void cancel() {
        canceled = true;
    }

    @Override
    public void find(String binFile, String sha1, List<SourceFileResult> results) {
        File binary = new File(binFile);
        if (canceled || !binary.isFile() || !results.isEmpty()) {
            return;
        }
        try {
            Optional<GAV> coordinates = findGAVFromFile(binFile);
            if (coordinates.isEmpty()) {
                coordinates = findLocalMavenCoordinates(binary);
            }
            if (coordinates.isPresent()) {
                String checksum = sha1 == null || sha1.isBlank() ? HashUtils.sha1Hash(binary) : sha1;
                findByCoordinates(binFile, checksum, coordinates.get(), results);
            }
        } catch (IOException | RuntimeException e) {
            Logger.debug(e);
        }
    }

    private void findByCoordinates(String binFile, String sha1, GAV gav, List<SourceFileResult> results)
            throws IOException {
        if (canceled || !safeGroupId(gav.getGroupId()) || !safePart(gav.getArtifactId())
                || !safePart(gav.getVersion()) || !sha1.matches("(?i)[0-9a-f]{40}")) {
            return;
        }

        String artifactUrl = BASE_URL + gav.getGroupId().replace('.', '/') + '/' + gav.getArtifactId()
                + '/' + gav.getVersion() + '/' + gav.getArtifactId() + '-' + gav.getVersion();
        String remoteChecksum = getString(URI.create(artifactUrl + ".jar.sha1").toURL()).trim();
        if (canceled || !sha1.equalsIgnoreCase(remoteChecksum)) {
            return;
        }

        String sourceUrl = artifactUrl + SOURCES_JAR;
        File existing = getMavenRepoSourceFile(gav);
        if (existing != null && existing.isFile()
                && validateAndAddSource(binFile, existing, existing, sourceUrl, results)) {
            return;
        }
        downloadSources(binFile, gav, sourceUrl, results);
    }

    private void downloadSources(String binFile, GAV gav, String sourceUrl, List<SourceFileResult> results)
            throws IOException {
        if (canceled) {
            return;
        }
        File downloaded = download(sourceUrl);
        if (downloaded == null) {
            return;
        }
        boolean retained = false;
        try {
            if (!canceled && downloaded.isFile() && SourceAttachUtil.isSourceCodeFor(downloaded.getAbsolutePath(), binFile)) {
                File persisted = persistCachedSourceInMavenRepo(gav, sourceUrl, downloaded, binFile);
                File source = persisted == null ? downloaded : persisted;
                if (persisted == null) {
                    results.add(new SourceFileResult(this, binFile, downloaded.getAbsolutePath(),
                            gav.getArtifactId() + '-' + gav.getVersion() + SOURCES_JAR, 100));
                    retained = true;
                } else {
                    results.add(new SourceFileResult(this, binFile, source, source, 100));
                    retained = source.equals(downloaded);
                }
                setDownloadUrl(sourceUrl);
            }
        } finally {
            if (!retained) {
                Files.deleteIfExists(downloaded.toPath());
            }
        }
    }

    protected File download(String url) throws IOException {
        String path = new UrlDownloader().download(url);
        return path == null ? null : new File(path);
    }

    protected File getLocalMavenRepository() {
        return SourceConstants.USER_M2_REPO_DIR;
    }

    // Some older artifacts lack pom.properties (including the old Alfresco JUnit
    // fixture); recover coordinates from the standard local repository layout.
    private Optional<GAV> findLocalMavenCoordinates(File binary) throws IOException {
        Path root = getLocalMavenRepository().getCanonicalFile().toPath();
        Path path = binary.getCanonicalFile().toPath();
        if (!path.startsWith(root)) {
            return Optional.empty();
        }
        Path relative = root.relativize(path);
        int count = relative.getNameCount();
        if (count < 4) {
            return Optional.empty();
        }
        String artifact = relative.getName(count - 3).toString();
        String version = relative.getName(count - 2).toString();
        if (!relative.getFileName().toString().equals(artifact + '-' + version + ".jar")) {
            return Optional.empty();
        }
        String group = relative.subpath(0, count - 3).toString().replace(File.separatorChar, '.');
        GAV gav = new GAV();
        gav.setGroupId(group);
        gav.setArtifactId(artifact);
        gav.setVersion(version);
        return Optional.of(gav);
    }

    private static boolean safeGroupId(String value) {
        return value != null && Arrays.stream(value.split("\\.", -1))
                .allMatch(part -> part.matches("[\\w-]+"));
    }

    private static boolean safePart(String value) {
        return value != null && value.matches("\\w[\\w.-]*") && !value.contains("..");
    }
}
