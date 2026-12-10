/*
 * Copyright 2026 Autessa, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.autessa.redact;

import com.autessa.generated.model.RedactItem;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * An audio upload in chunks, for one item. Not thread-safe; write from one thread.
 *
 * <p>Each channel has its own sequence, starting at 0. When the call ends, {@link #finish()}
 * uploads what is left and finalizes, with the chunk count per channel (a plain number for mono),
 * then waits for the redaction of the full audio.
 *
 * <p>If the server reports chunks missing at finalize, they are re-sent once and finalize runs
 * again. To do that without holding the call in memory, every sent chunk is also kept in a temporary
 * spool file, encrypted (AES-256-GCM) with a key that exists only in this object. The spool is deleted
 * when finalize ends (whatever the outcome) or on {@link #close()}.
 */
public final class ChunkedUpload implements AutoCloseable {

  /** 1 MiB per chunk unless you choose otherwise (the server allows up to 5 MB). */
  public static final int DEFAULT_CHUNK_BYTES = 1024 * 1024;

  private static final int IV_BYTES = 12;
  private static final int TAG_BITS = 128;

  private final Redact redact;
  private final String itemId;
  private final int chunkBytes;
  private final ByteArrayOutputStream[] buffers;
  private final int[] nextSeq;
  private boolean finished;

  // The resend spool: per channel, the {offset, length} of each seq in the file.
  private final List<List<long[]>> spooled = new ArrayList<>();
  private final SecureRandom random = new SecureRandom();
  private Path spoolPath;
  private FileChannel spool;
  private SecretKey spoolKey;
  private long spoolEnd;

  ChunkedUpload(Redact redact, String itemId, int channels, int chunkBytes) {
    if (chunkBytes < 1 || chunkBytes > Redact.MAX_CHUNK_BYTES) {
      throw new IllegalArgumentException("chunkBytes must be between 1 and 5 MB");
    }
    this.redact = redact;
    this.itemId = itemId;
    this.chunkBytes = chunkBytes;
    this.buffers = new ByteArrayOutputStream[channels];
    this.nextSeq = new int[channels];
    for (int i = 0; i < channels; i++) {
      buffers[i] = new ByteArrayOutputStream();
      spooled.add(new ArrayList<>());
    }
  }

  public String itemId() {
    return itemId;
  }

  /** How many chunks have been uploaded on a channel so far. */
  public int chunksSent(int channel) {
    return nextSeq[channel];
  }

  /** Adds audio for a channel. Full chunks are uploaded right away. */
  public ChunkedUpload write(int channel, byte[] audio) {
    if (finished) {
      throw new IllegalStateException("This upload is already finished");
    }
    if (channel < 0 || channel >= buffers.length) {
      throw new IllegalArgumentException("channel must be 0" + (buffers.length > 1 ? " or 1" : "") + ": " + channel);
    }
    ByteArrayOutputStream buf = buffers[channel];
    buf.write(audio, 0, audio.length);
    while (buf.size() >= chunkBytes) {
      byte[] all = buf.toByteArray();
      byte[] chunk = new byte[chunkBytes];
      System.arraycopy(all, 0, chunk, 0, chunkBytes);
      send(channel, chunk);
      buf.reset();
      buf.write(all, chunkBytes, all.length - chunkBytes);
    }
    return this;
  }

  /** Uploads any partial chunks now (for example before a pause). */
  public void flush() {
    for (int ch = 0; ch < buffers.length; ch++) {
      if (buffers[ch].size() > 0) {
        send(ch, buffers[ch].toByteArray());
        buffers[ch].reset();
      }
    }
  }

  /** Uploads what is left, finalizes, and waits for the redacted result. */
  public RedactItem finish() {
    finishNoWait();
    return redact.waitForItem(itemId);
  }

  /**
   * Uploads what is left and finalizes, without waiting. Chunks the server reports missing are
   * re-sent once from the spool; if any are still missing this throws a {@link
   * com.autessa.core.errors.ValidationException} (code {@code MISSING_CHUNKS}) naming each channel and seq.
   */
  public void finishNoWait() {
    if (finished) {
      throw new IllegalStateException("This upload is already finished");
    }
    try {
      flush();
      finished = true;
      redact.finalizeNoWait(itemId, totalChunks(), this::spooledChunk);
    } finally {
      finished = true;
      deleteSpool();
    }
  }

  /** The chunks sent so far, per channel (what finalize sends as {@code totalChunks}). */
  public Map<Integer, Integer> totalChunks() {
    Map<Integer, Integer> counts = new LinkedHashMap<>();
    for (int ch = 0; ch < nextSeq.length; ch++) {
      counts.put(ch, nextSeq[ch]);
    }
    return counts;
  }

  /**
   * Deletes the resend spool. Call it (or use try-with-resources) when you abandon an upload without
   * finishing it; {@link #finish()} already does. The item is not finalized.
   */
  @Override
  public void close() {
    finished = true;
    deleteSpool();
  }

  /** The spool file, while there is one (for tests). */
  Path spoolPath() {
    return spoolPath;
  }

  private void send(int channel, byte[] chunk) {
    int seq = nextSeq[channel];
    redact.appendChunk(itemId, channel, seq, chunk);
    keep(channel, seq, chunk);
    nextSeq[channel]++;
  }

  // ---------------------------------------------------------------- spool

  private void keep(int channel, int seq, byte[] chunk) {
    try {
      if (spool == null) {
        KeyGenerator kg = KeyGenerator.getInstance("AES");
        kg.init(256, random);
        spoolKey = kg.generateKey();
        spoolPath = Files.createTempFile("autessa-chunks-", ".spool");
        spoolPath.toFile().deleteOnExit();
        spool = FileChannel.open(spoolPath, StandardOpenOption.READ, StandardOpenOption.WRITE);
      }
      byte[] iv = new byte[IV_BYTES];
      random.nextBytes(iv);
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(Cipher.ENCRYPT_MODE, spoolKey, new GCMParameterSpec(TAG_BITS, iv));
      c.updateAAD(aad(channel, seq));
      byte[] sealed = c.doFinal(chunk);
      ByteBuffer record = ByteBuffer.allocate(IV_BYTES + sealed.length).put(iv).put(sealed);
      record.flip();
      long at = spoolEnd;
      while (record.hasRemaining()) {
        spoolEnd += spool.write(record, spoolEnd);
      }
      List<long[]> index = spooled.get(channel);
      long[] entry = {at, IV_BYTES + sealed.length};
      if (seq < index.size()) {
        index.set(seq, entry);
      } else {
        index.add(entry);
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Could not keep the chunk for a possible resend", e);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Could not encrypt the chunk for a possible resend", e);
    }
  }

  /** A sent chunk, read back from the spool, or null when it is not there. */
  private byte[] spooledChunk(int channel, int seq) {
    if (spool == null || channel < 0 || channel >= spooled.size() || seq < 0 || seq >= spooled.get(channel).size()) {
      return null;
    }
    long[] entry = spooled.get(channel).get(seq);
    try {
      ByteBuffer record = ByteBuffer.allocate((int) entry[1]);
      long at = entry[0];
      while (record.hasRemaining()) {
        int n = spool.read(record, at);
        if (n < 0) {
          return null;
        }
        at += n;
      }
      byte[] all = record.array();
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(Cipher.DECRYPT_MODE, spoolKey, new GCMParameterSpec(TAG_BITS, all, 0, IV_BYTES));
      c.updateAAD(aad(channel, seq));
      return c.doFinal(all, IV_BYTES, all.length - IV_BYTES);
    } catch (IOException | GeneralSecurityException e) {
      return null;
    }
  }

  private static byte[] aad(int channel, int seq) {
    return ByteBuffer.allocate(8).putInt(channel).putInt(seq).array();
  }

  private void deleteSpool() {
    try {
      if (spool != null) {
        spool.close();
      }
    } catch (IOException ignored) {
      // Closing a temp file; the delete below still runs.
    }
    try {
      if (spoolPath != null) {
        Files.deleteIfExists(spoolPath);
      }
    } catch (IOException ignored) {
      // deleteOnExit is the fallback.
    }
    spool = null;
    spoolPath = null;
    spoolKey = null;
    for (List<long[]> index : spooled) {
      index.clear();
    }
  }
}
