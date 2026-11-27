package com.mypetstore.order;

import java.math.BigDecimal;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderProductMapper {
    @Select("""
            SELECT id, sku, name, cover_image AS coverImage, price, stock, status, version
            FROM product
            WHERE id = #{productId}
            FOR UPDATE
            """)
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    Product lockProduct(@Param("productId") long productId);

    @Update("""
            UPDATE product
            SET stock = stock - #{quantity}, version = version + 1
            WHERE id = #{productId} AND version = #{version}
              AND status = 'ON_SALE' AND stock >= #{quantity}
            """)
    int deductStock(@Param("productId") long productId, @Param("version") long version,
                    @Param("quantity") int quantity);

    @Update("""
            UPDATE product
            SET stock = stock + #{quantity}, version = version + 1
            WHERE id = #{productId} AND version = #{version} AND stock <= 2147483647 - #{quantity}
            """)
    int restoreStock(@Param("productId") long productId, @Param("version") long version,
                     @Param("quantity") int quantity);

    record Product(long id, String sku, String name, String coverImage, BigDecimal price,
                   int stock, String status, long version) {
    }
}
