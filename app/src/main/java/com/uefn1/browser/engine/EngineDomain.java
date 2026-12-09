package com.uefn1.browser.engine;

/** Processing domains managed by the browser engine layer. */
public enum EngineDomain {
    JAVASCRIPT, HTML_PARSER, CSS_PARSER, STYLE_RESOLVER, LAYOUT,
    GRAPHICS, NETWORK, IMAGE_DECODER, MEDIA, FONT, WEBASSEMBLY
}
