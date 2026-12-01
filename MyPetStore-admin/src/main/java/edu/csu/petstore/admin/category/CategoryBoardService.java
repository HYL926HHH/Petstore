package edu.csu.petstore.admin.category;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class CategoryBoardService {

    private final JdbcTemplate jdbcTemplate;

    public CategoryBoardService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Group> load() {
        try {
            List<Row> rows = jdbcTemplate.query(
                    "SELECT c.id, c.code, c.parent_id, c.name, "
                            + "(SELECT COUNT(*) FROM product p WHERE p.category_id = c.id) AS product_count "
                            + "FROM category c ORDER BY c.sort_order, c.id",
                    (rs, n) -> new Row(
                            rs.getLong("id"),
                            rs.getString("code"),
                            (Long) rs.getObject("parent_id"),
                            rs.getString("name"),
                            rs.getInt("product_count")));
            Map<String, Row> roots = new LinkedHashMap<>();
            Map<Long, List<Row>> children = new LinkedHashMap<>();
            for (Row row : rows) {
                if (row.parentId == null) {
                    roots.put(row.code, row);
                } else {
                    children.computeIfAbsent(row.parentId, key -> new ArrayList<>()).add(row);
                }
            }
            List<Group> groups = new ArrayList<>();
            groups.add(single("猫", roots.get("CATS"), children));
            groups.add(single("狗", roots.get("DOGS"), children));
            groups.add(exotic(roots, children));
            groups.add(single("鸟", roots.get("BIRDS"), children));
            return groups;
        } catch (DataAccessException ex) {
            return List.of();
        }
    }

    private static Group single(String title, Row root, Map<Long, List<Row>> children) {
        if (root == null) {
            return new Group(title, "", List.of(), 0);
        }
        Branch branch = branch(root, children);
        return new Group(title, root.name, List.of(branch), branch.products);
    }

    private static Group exotic(Map<String, Row> roots, Map<Long, List<Row>> children) {
        List<Branch> branches = new ArrayList<>();
        int total = 0;
        for (String code : List.of("FISH", "REPTILES")) {
            Row root = roots.get(code);
            if (root == null) {
                continue;
            }
            Branch branch = branch(root, children);
            branches.add(branch);
            total += branch.products;
        }
        return new Group("异宠", "水族、爬宠", branches, total);
    }

    private static Branch branch(Row root, Map<Long, List<Row>> children) {
        List<Child> items = new ArrayList<>();
        int total = root.products;
        for (Row child : children.getOrDefault(root.id, List.of())) {
            items.add(new Child(child.name, child.products));
            total += child.products;
        }
        return new Branch(root.name, items, total);
    }

    private record Row(long id, String code, Long parentId, String name, int products) {
    }

    public record Child(String name, int products) {
    }

    public record Branch(String name, List<Child> children, int products) {
    }

    public record Group(String title, String storedName, List<Branch> branches, int products) {
    }
}
