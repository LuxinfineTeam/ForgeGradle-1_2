/*
 * A Gradle plugin for the creation of Minecraft mods and MinecraftForge plugins.
 * Copyright (C) 2013-2019 Minecraft Forge
 * Copyright (C) 2020-2023 anatawa12 and other contributors
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301
 * USA
 */
package net.minecraftforge.gradle.tasks.abstractutil;

import net.minecraftforge.gradle.AtomicCacheFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class EtagDownload {
    private EtagDownload() {}

    /** Returns the HTTP status; the caller decides how failures affect its Gradle task. */
    public static int fetch(URL url, File file, String etag, String userAgent) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        try {
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", userAgent);
            connection.setRequestProperty("If-None-Match", etag);
            int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_OK) {
                try (InputStream stream = connection.getInputStream()) {
                    AtomicCacheFile.copy(file, stream);
                }
                String nextEtag = connection.getHeaderField("ETag");
                Path sidecar = file.toPath().resolveSibling(file.getName() + ".etag");
                if (nextEtag == null || nextEtag.isEmpty()) {
                    Files.deleteIfExists(sidecar);
                } else {
                    AtomicCacheFile.write(sidecar.toFile(), nextEtag.getBytes(StandardCharsets.UTF_8));
                }
            }
            return status;
        } finally {
            connection.disconnect();
        }
    }
}
