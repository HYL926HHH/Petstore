package com.mypetstore.product;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ProductMapper extends BaseMapper<ProductSummary> {

    @Select("""
            SELECT id, name, price, stock
            FROM product
            WHERE status = #{status}
            ORDER BY sort_order ASC, id ASC
            LIMIT 1
            """)
    ProductSummary selectFirstByStatus(@Param("status") String status);
}
