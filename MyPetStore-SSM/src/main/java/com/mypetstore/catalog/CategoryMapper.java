package com.mypetstore.catalog;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CategoryMapper {
    @Select("""
            SELECT id, parent_id AS parentId, code, name
            FROM category
            ORDER BY sort_order ASC, id ASC
            """)
    List<CategoryRow> selectNavigationRows();
}
