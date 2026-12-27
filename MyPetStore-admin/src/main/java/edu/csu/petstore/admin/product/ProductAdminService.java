package edu.csu.petstore.admin.product;

import edu.csu.petstore.admin.config.PetPhotoConfig;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class ProductAdminService {

    private static final Set<String> IMAGE_TYPES = Set.of("jpg", "jpeg", "png", "webp", "gif");
    private static final DateTimeFormatter SKU_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final JdbcTemplate jdbcTemplate;
    private final Path photoDir;

    public ProductAdminService(JdbcTemplate jdbcTemplate, PetPhotoConfig petPhotoConfig) {
        this.jdbcTemplate = jdbcTemplate;
        this.photoDir = petPhotoConfig.photoDir();
    }

    public Catalog load() {
        try {
            List<Choice> choices = jdbcTemplate.query(
                    "SELECT c.id, c.name, parent.name AS parent_name, parent.code AS parent_code "
                            + "FROM category c JOIN category parent ON parent.id = c.parent_id "
                            + "ORDER BY parent.sort_order, c.sort_order, c.id",
                    (rs, n) -> new Choice(
                            rs.getLong("id"),
                            groupTitle(rs.getString("parent_code")),
                            rs.getString("parent_name"),
                            rs.getString("name")));
            List<Pet> pets = jdbcTemplate.query(
                    "SELECT p.name, p.cover_image, p.summary, p.age_text, p.temperament, p.vaccinated, p.weight_kg, "
                            + "c.name AS category_name, parent.code AS parent_code "
                            + "FROM product p "
                            + "JOIN category c ON c.id = p.category_id "
                            + "JOIN category parent ON parent.id = c.parent_id "
                            + "ORDER BY p.id DESC",
                    (rs, n) -> new Pet(
                            rs.getString("name"),
                            rs.getString("cover_image"),
                            blank(rs.getString("summary")),
                            blank(rs.getString("age_text")),
                            blank(rs.getString("temperament")),
                            vaccine(rs.getObject("vaccinated")),
                            weight(rs.getBigDecimal("weight_kg")),
                            groupTitle(rs.getString("parent_code")),
                            rs.getString("category_name")));
            return new Catalog(true, choices, pets);
        } catch (DataAccessException ex) {
            return Catalog.unavailable();
        }
    }

    public String create(Long categoryId, String rawName, String rawIntro, String rawAge, String rawTemperament,
                         String vaccinated, String rawWeight, String rawPrice, String rawStock, MultipartFile photo) {
        String name = rawName == null ? "" : rawName.trim();
        String intro = rawIntro == null ? "" : rawIntro.trim();
        String age = rawAge == null ? "" : rawAge.trim();
        String temperament = rawTemperament == null ? "" : rawTemperament.trim();
        if (name.isEmpty() || name.length() > 120) {
            return "请填写宠物名称";
        }
        if (intro.isEmpty() || intro.length() > 500) {
            return "请填写宠物介绍，最多 500 字";
        }
        if (age.isEmpty() || age.length() > 20) {
            return "请填写年龄";
        }
        if (temperament.isEmpty() || temperament.length() > 50) {
            return "请填写性格";
        }
        if (!"1".equals(vaccinated) && !"0".equals(vaccinated)) {
            return "请选择疫苗情况";
        }
        BigDecimal weight = decimal(rawWeight);
        if (weight == null || weight.signum() <= 0 || weight.compareTo(new BigDecimal("999.99")) > 0) {
            return "请填写体重，单位千克";
        }
        BigDecimal price = decimal(rawPrice);
        if (price == null || price.signum() <= 0) {
            return "请填写大于 0 的价格";
        }
        Integer stock = integer(rawStock);
        if (stock == null || stock < 0) {
            return "请填写库存";
        }
        if (categoryId == null || !isSecondLevel(categoryId)) {
            return "请选择猫、狗、异宠或鸟下面的分类";
        }
        String saved = savePhoto(photo);
        if (saved.startsWith("错误:")) {
            return saved.substring(3);
        }
        String sku = "PET" + SKU_TIME.format(LocalDateTime.now());
        try {
            jdbcTemplate.update(
                    "INSERT INTO product (sku, category_id, name, summary, description, cover_image, price, stock, status, "
                            + "age_text, temperament, vaccinated, weight_kg) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'ON_SALE', ?, ?, ?, ?)",
                    sku, categoryId, name, intro, intro, saved, price, stock, age, temperament, Integer.parseInt(vaccinated), weight);
            Long productId = jdbcTemplate.queryForObject("SELECT id FROM product WHERE sku = ?", Long.class, sku);
            jdbcTemplate.update(
                    "INSERT INTO product_image (product_id, image_path, alt_text, sort_order) VALUES (?, ?, ?, 0)",
                    productId, saved, name);
        } catch (DataAccessException ex) {
            return "宠物没有保存成功";
        }
        return null;
    }

    private boolean isSecondLevel(long categoryId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM category WHERE id = ? AND parent_id IS NOT NULL",
                Integer.class, categoryId);
        return count != null && count == 1;
    }

    private String savePhoto(MultipartFile photo) {
        if (photo == null || photo.isEmpty()) {
            return "错误:请从本机选择宠物照片";
        }
        String original = photo.getOriginalFilename() == null ? "" : photo.getOriginalFilename();
        String ext = extension(original);
        if (!IMAGE_TYPES.contains(ext)) {
            return "错误:照片请使用 jpg、png、webp 或 gif";
        }
        try {
            Files.createDirectories(photoDir);
            String filename = UUID.randomUUID() + "." + ext;
            photo.transferTo(photoDir.resolve(filename));
            return "pet-photos/" + filename;
        } catch (IOException ex) {
            return "错误:照片没有保存成功";
        }
    }

    private static String extension(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static BigDecimal decimal(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Integer integer(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String groupTitle(String parentCode) {
        return switch (parentCode) {
            case "CATS" -> "猫";
            case "DOGS" -> "狗";
            case "BIRDS" -> "鸟";
            case "FISH", "REPTILES" -> "异宠";
            default -> "其他";
        };
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? "未填写" : value;
    }

    private static String vaccine(Object value) {
        if (value == null) {
            return "未填写";
        }
        if (value instanceof Boolean flag) {
            return flag ? "已打" : "未打";
        }
        if (value instanceof Number number) {
            return number.intValue() == 1 ? "已打" : "未打";
        }
        String text = value.toString();
        if ("1".equals(text) || "true".equalsIgnoreCase(text)) {
            return "已打";
        }
        if ("0".equals(text) || "false".equalsIgnoreCase(text)) {
            return "未打";
        }
        return "未填写";
    }

    private static String weight(BigDecimal value) {
        return value == null ? "未填写" : value.stripTrailingZeros().toPlainString() + " kg";
    }

    public record Choice(long id, String group, String parentName, String name) {
        public String label() {
            return group + " / " + parentName + " / " + name;
        }
    }

    public record Pet(String name, String photo, String intro, String age, String temperament,
                       String vaccine, String weight, String group, String categoryName) {
    }

    public record Catalog(boolean available, List<Choice> choices, List<Pet> pets) {
        static Catalog unavailable() {
            return new Catalog(false, List.of(), List.of());
        }
    }
}
