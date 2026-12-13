package com.railserve.service;

import com.railserve.entity.Entities.Product;
import com.railserve.entity.Enums.OrderType;
import com.railserve.repository.Repositories.ProductRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * Product catalogue: read very often, changes only when stock changes. Cached for at most 30 s and evicted by every order operation
 * that changes stock (OrderService). The cache never decides correctness: stock is enforced by the atomic UPDATE at purchase time.
 */
@Service @RequiredArgsConstructor
public class CatalogService {
    private final ProductRepository products;

    @Cacheable(cacheNames = "products", key = "#type == null ? 'ALL' : #type.name()")
    public List<Product> list(OrderType type) { return type == null ? products.findAll() : products.findByType(type); }
}
