// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.crossmod.bq;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.miaokatze.miaokatzecore.api.io.AtomicFilePublisher;

/** Completion receipt; callers must first verify the actual BQ definition file. */
final class BqStampFile {

    private BqStampFile() {}

    static boolean matches(File file, String version, int definitionRevision) throws IOException {
        if (!file.isFile()) return false;
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            JsonObject stamp = new JsonParser().parse(reader)
                .getAsJsonObject();
            if (!stamp.has("version") || !stamp.get("version")
                .isJsonPrimitive()
                || !stamp.getAsJsonPrimitive("version")
                    .isString()
                || !version.equals(
                    stamp.get("version")
                        .getAsString())
                || !stamp.has("definitionRevision")
                || !stamp.get("definitionRevision")
                    .isJsonPrimitive())
                return false;
            JsonPrimitive revision = stamp.getAsJsonPrimitive("definitionRevision");
            return revision.isNumber() && revision.getAsBigDecimal()
                .intValueExact() == definitionRevision;
        } catch (RuntimeException malformed) {
            throw new IOException("Invalid GTSWN BQ completion stamp", malformed);
        }
    }

    static void write(File file, String version, int definitionRevision) throws IOException {
        JsonObject stamp = new JsonObject();
        stamp.addProperty("version", version);
        stamp.addProperty("definitionRevision", definitionRevision);
        Files.createDirectories(
            file.toPath()
                .toAbsolutePath()
                .getParent());
        AtomicFilePublisher.publishAtomic(
            file.toPath(),
            stamp.toString()
                .getBytes(StandardCharsets.UTF_8));
    }
}
