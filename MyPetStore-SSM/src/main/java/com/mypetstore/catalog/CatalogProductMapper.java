package com.mypetstore.catalog;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CatalogProductMapper {
    @Select("""
            SELECT id, name, summary, cover_image AS coverImage, price, stock
            FROM product
            WHERE status = #{status}
            ORDER BY created_at DESC, id DESC
            LIMIT 3
            """)
    List<CatalogProductRow> selectNewestOnSale(@Param("status") String status);

    @Select("""
            SELECT id, name, summary, cover_image AS coverImage, price, stock
            FROM product
            WHERE status = #{status}
            ORDER BY sort_order ASC, id ASC
            LIMIT 4
            """)
    List<CatalogProductRow> selectFeaturedOnSale(@Param("status") String status);

    long countCatalog(@Param("filter") CatalogProductFilter filter);

    List<CatalogProductRow> selectCatalog(@Param("filter") CatalogProductFilter filter,
                                         @Param("offset") long offset, @Param("pageSize") int pageSize);

    ProductDetailRow selectDetail(@Param("id") long id, @Param("status") String status);

    List<ProductImageRow> selectGallery(@Param("productId") long productId);
}
