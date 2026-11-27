package com.mypetstore.cart;

import java.util.List;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CartMapper {
    @Select("""
            SELECT c.id AS itemId, c.product_id AS productId, c.quantity, c.version,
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

    @Select("""
            SELECT id AS itemId, product_id AS productId, quantity, version
            FROM cart_item
            WHERE user_id = #{userId}
            ORDER BY id
            """)
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    List<CartItemStateRow> selectCheckoutItems(@Param("userId") long userId);

    @Select("""
            SELECT stock, status FROM product WHERE id = #{productId} FOR SHARE
            """)
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    CartProductStateRow selectProductForShare(@Param("productId") long productId);

    @Select("""
            SELECT id AS itemId, product_id AS productId, quantity, version
            FROM cart_item
            WHERE user_id = #{userId} AND product_id = #{productId}
            """)
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    CartItemStateRow selectItemForProduct(@Param("userId") long userId, @Param("productId") long productId);

    @Select("""
            SELECT id AS itemId, product_id AS productId, quantity, version
            FROM cart_item
            WHERE id = #{itemId} AND user_id = #{userId}
            """)
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    CartItemStateRow selectOwnedItem(@Param("userId") long userId, @Param("itemId") long itemId);

    @Select("SELECT COUNT(*) FROM cart_item WHERE user_id = #{userId}")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    long countItems(@Param("userId") long userId);

    @Insert("""
            INSERT INTO cart_item (user_id, product_id, quantity)
            VALUES (#{userId}, #{productId}, #{quantity})
            """)
    int insertItem(@Param("userId") long userId, @Param("productId") long productId, @Param("quantity") int quantity);

    @Update("""
            UPDATE cart_item
            SET quantity = #{quantity}, version = version + 1
            WHERE id = #{itemId} AND user_id = #{userId} AND version = #{expectedVersion}
            """)
    int updateQuantity(@Param("userId") long userId, @Param("itemId") long itemId,
                       @Param("expectedVersion") long expectedVersion, @Param("quantity") int quantity);

    @Delete("""
            DELETE FROM cart_item
            WHERE id = #{itemId} AND user_id = #{userId} AND version = #{expectedVersion}
            """)
    int deleteItem(@Param("userId") long userId, @Param("itemId") long itemId,
                   @Param("expectedVersion") long expectedVersion);
}
