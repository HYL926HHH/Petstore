package com.mypetstore.catalog;

import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class PetPhotoResourceConfig implements WebMvcConfigurer {
    private final Path photoDir;

    public PetPhotoResourceConfig(@Value("${mypetstore.photo-dir:}") String photoDir) {
        this.photoDir = CatalogImageResolver.resolvePhotoDir(photoDir);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = photoDir.toUri().toString();
        if (!location.endsWith("/")) {
            location = location + "/";
        }
        registry.addResourceHandler("/pet-photos/**").addResourceLocations(location);
    }
}
