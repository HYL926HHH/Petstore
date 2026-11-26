package com.mypetstore.cart;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CartMapper {
    @Select("""
            SELECT c.id AS itemId, c.product_id AS productId, c.quantity,
                   p.name, p.cover_image AS coverImage, p.price, p.stock, p.status
            FROM cart_item c
            JOIN product p ON p.id = c.product_id
            WHERE c.user_id = #{userId}
            ORDER BY c.id
            """)
    @Options(useCache = false)
    List<CartItemRow> selectItems(@Param("userId") long userId);

    @Select("""
            SELECT COALESCE(SUM(quantity), 0)
            FROM cart_item
            WHERE user_id = #{userId}
            """)
    @Options(useCache = false)
    long sumQuantity(@Param("userId") long userId);
}
