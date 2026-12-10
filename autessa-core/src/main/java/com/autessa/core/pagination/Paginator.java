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

package com.autessa.core.pagination;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Every list call returns one of these. Loop over it and the next page is fetched only when you
 * reach it:
 *
 * <pre>{@code
 * for (RedactJob job : redact.listJobs()) { ... }
 * List<RedactJob> first50 = redact.listJobs().take(50);
 * }</pre>
 *
 * <p>The Autessa APIs page in four different ways ({@code after}/{@code next}, page numbers, {@code
 * nextCursor}/{@code hasMore}, and {@code cursor}/{@code nextCursor}). This hides all of them.
 */
public final class Paginator<T> implements Iterable<T> {

  private final Function<String, Page<T>> fetchPage;

  /**
   * @param fetchPage fetches a page given the previous page's {@link Page#next()} token ({@code null}
   *     for the first page)
   */
  public Paginator(Function<String, Page<T>> fetchPage) {
    this.fetchPage = Objects.requireNonNull(fetchPage, "fetchPage");
  }

  @Override
  public Iterator<T> iterator() {
    Iterator<Page<T>> pages = pages().iterator();
    return new Iterator<>() {
      private Iterator<T> current = java.util.Collections.emptyIterator();

      @Override
      public boolean hasNext() {
        while (!current.hasNext()) {
          if (!pages.hasNext()) {
            return false;
          }
          current = pages.next().items().iterator();
        }
        return true;
      }

      @Override
      public T next() {
        if (!hasNext()) {
          throw new NoSuchElementException();
        }
        return current.next();
      }
    };
  }

  /** Iterates page by page instead of item by item. */
  public Iterable<Page<T>> pages() {
    return () ->
        new Iterator<>() {
          private boolean started;
          private String token;
          private boolean done;

          @Override
          public boolean hasNext() {
            return !done;
          }

          @Override
          public Page<T> next() {
            if (done) {
              throw new NoSuchElementException();
            }
            Page<T> page = fetchPage.apply(started ? token : null);
            started = true;
            String next = page.next();
            // Stop on the last page, and never loop forever if the server repeats a token.
            if (!page.hasNext() || next.equals(token)) {
              done = true;
            }
            token = next;
            return page;
          }
        };
  }

  public Stream<T> stream() {
    return StreamSupport.stream(Spliterators.spliteratorUnknownSize(iterator(), Spliterator.ORDERED), false);
  }

  /** Up to {@code max} items, fetching only the pages needed. */
  public List<T> take(int max) {
    List<T> out = new ArrayList<>();
    Iterator<T> it = iterator();
    while (out.size() < max && it.hasNext()) {
      out.add(it.next());
    }
    return out;
  }

  /** Every item. Careful with very long lists. */
  public List<T> toList() {
    return take(Integer.MAX_VALUE);
  }
}
