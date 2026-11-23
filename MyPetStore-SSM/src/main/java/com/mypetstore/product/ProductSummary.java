package com.mypetstore.product;

import java.math.BigDecimal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

/** Read-only projection of the existing product table, not a complete product entity. */
@Getter
@Setter
@TableName("product")
public class ProductSummary {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private String name;
    private BigDecimal price;
    private Integer stock;
}
