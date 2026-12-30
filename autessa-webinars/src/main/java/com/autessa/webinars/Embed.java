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

package com.autessa.webinars;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The webinar on your own page: registration, waiting room, the live room with chat, and the replay, in
 * an iframe that sizes itself. Works in any page or framework; a custom domain is simply the domain of
 * the page you put it on. Only the sites the host allowed ({@link LinksInput#embed}) can show it.
 *
 * <pre>{@code
 * Webinar w = webinars.get(id);
 * String html = Embed.snippet(w.embedUrl(), Embed.View.REGISTER);
 * }</pre>
 */
public final class Embed {

  /** The first screen. Leave it out for the host's choice. */
  public enum View {
    /** The registration form. */
    REGISTER,
    /** The room. */
    WATCH,
    /** The replay. */
    REPLAY;

    String param() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  private static final int MIN_HEIGHT = 320;
  private static final int MAX_HEIGHT = 4000;
  private static final int DEFAULT_HEIGHT = 720;
  private static final String RESIZE = "autessa-webinar:resize";
  private static final Pattern PATH = Pattern.compile("^/embed/webinar/[A-Za-z0-9_-]{16,64}$");

  private Embed() {}

  /** See {@link #snippet(String, View, Integer, String)}. */
  public static String snippet(String embedUrl) {
    return snippet(embedUrl, null, null, null);
  }

  /** See {@link #snippet(String, View, Integer, String)}. */
  public static String snippet(String embedUrl, View view) {
    return snippet(embedUrl, view, null, null);
  }

  /**
   * HTML to paste into a page (a CMS, a site builder): the iframe and a small script that follows the
   * height the webinar reports. It accepts that message only from the webinar's own origin and frame.
   *
   * @param embedUrl the webinar's embed link ({@link Webinar#embedUrl()})
   * @param view the first screen, or {@code null} for the host's choice
   * @param height height before the page reports its own, in pixels, or {@code null} for 720
   * @param title the iframe's title, for screen readers, or {@code null} for "Webinar"
   * @throws IllegalArgumentException when {@code embedUrl} isn't an https {@code /embed/webinar/<id>} link
   */
  public static String snippet(String embedUrl, View view, Integer height, String title) {
    Src url = src(embedUrl, view);
    String path = url.path();
    String id = "autessa-webinar-" + path.substring(path.lastIndexOf('/') + 1);
    int h = clampHeight(height == null ? DEFAULT_HEIGHT : height);
    return "<iframe id=\"" + id + "\" src=\"" + escapeAttr(url.href()) + "\" title=\""
        + escapeAttr(title == null ? "Webinar" : title) + "\" "
        + "style=\"width:100%;height:" + h + "px;border:0\" allow=\"autoplay; fullscreen; picture-in-picture; screen-wake-lock\""
        + " allowfullscreen></iframe>\n"
        + "<script>(function(){var f=document.getElementById('" + id + "');window.addEventListener('message',function(e){"
        + "if(e.origin!=='" + url.origin() + "'||!f||e.source!==f.contentWindow)return;var d=e.data;"
        + "if(d&&d.type==='" + RESIZE + "'&&typeof d.height==='number')f.style.height=Math.max(" + MIN_HEIGHT
        + ",Math.min(" + MAX_HEIGHT + ",Math.round(d.height)))+'px';});})();</script>";
  }

  private record Src(String origin, String path, String href) {}

  /** The embed address with the first screen chosen, checked to be an https {@code /embed/webinar/<id>} link. */
  private static Src src(String embedUrl, View view) {
    URI uri;
    try {
      uri = new URI(embedUrl == null ? "" : embedUrl.trim());
    } catch (URISyntaxException e) {
      throw new IllegalArgumentException("embedUrl must be the webinar's embed link (Webinar.embedUrl).", e);
    }
    if (uri.getScheme() == null || uri.isOpaque() || uri.getHost() == null) {
      throw new IllegalArgumentException("embedUrl must be the webinar's embed link (Webinar.embedUrl).");
    }
    String path = uri.getRawPath() == null ? "" : uri.getRawPath();
    if (!"https".equalsIgnoreCase(uri.getScheme()) || !PATH.matcher(path).matches()) {
      throw new IllegalArgumentException("embedUrl must be the webinar's https embed link (Webinar.embedUrl).");
    }
    String host = uri.getHost().toLowerCase(Locale.ROOT);
    String origin = "https://" + host + (uri.getPort() == -1 || uri.getPort() == 443 ? "" : ":" + uri.getPort());
    String userInfo = uri.getRawUserInfo() == null ? "" : uri.getRawUserInfo() + "@";
    String query = uri.getRawQuery();
    if (view != null) {
      List<String> kept = new ArrayList<>();
      if (query != null && !query.isEmpty()) {
        for (String part : query.split("&")) {
          if (!part.equals("view") && !part.startsWith("view=")) kept.add(part);
        }
      }
      kept.add("view=" + view.param());
      query = String.join("&", kept);
    }
    String href = origin.replace("https://", "https://" + userInfo) + path
        + (query == null || query.isEmpty() ? "" : "?" + query)
        + (uri.getRawFragment() == null ? "" : "#" + uri.getRawFragment());
    return new Src(origin, path, href);
  }

  private static int clampHeight(double h) {
    return (int) Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, Math.round(h)));
  }

  private static String escapeAttr(String s) {
    return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
