package com.mypetstore.catalog;

import java.util.regex.Pattern;

import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

@Component
public class CatalogImageResolver {
    private static final String PLACEHOLDER = "/images/logo.png";
    private static final Pattern SITE_IMAGE = Pattern.compile(
            "images/(?:[a-zA-Z0-9_-]+/)*[a-zA-Z0-9_.-]+\\.(?:jpe?g|png|gif|svg)", Pattern.CASE_INSENSITIVE);

    private final ResourceLoader resources;

    public CatalogImageResolver(ResourceLoader resources) {
        this.resources = resources;
    }

    public String resolve(String path) {
        if (path != null && SITE_IMAGE.matcher(path).matches()
                && resources.getResource("classpath:/static/" + path).isReadable()) {
            return "/" + path;
        }
        return PLACEHOLDER;
    }
}
