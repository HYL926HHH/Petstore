package com.mypetstore.product;

import java.util.Optional;

import org.springframework.stereotype.Service;

@Service
public class ProductService {

    private final ProductMapper productMapper;

    public ProductService(ProductMapper productMapper) {
        this.productMapper = productMapper;
    }

    public Optional<ProductSummary> findFirstOnSale() {
        return Optional.ofNullable(productMapper.selectFirstByStatus("ON_SALE"));
    }
}
