package io.github.adalberto.bedrockmcp.catalog;

import java.util.List;

import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** SAMPLE business REST API (the API you want to drive with natural language). */
@Tag(name = "Catalog", description = "Sample business REST API (replace with yours). The same operations are the MCP tools.")
@RestController
@RequestMapping("/api/v1")
public class CatalogController {

    private final CatalogService service;

    public CatalogController(CatalogService service) {
        this.service = service;
    }

    @Operation(summary = "Search the product catalog", description = "Free-text and/or category filter. Returns up to 20 products. MCP tool: search_products.")
    @GetMapping("/products")
    public List<Product> search(
            @Parameter(description = "Free text over name/category, e.g. tent") @RequestParam(required = false) String query,
            @Parameter(description = "footwear | apparel | camping") @RequestParam(required = false) String category) {
        return service.search(query, category);
    }

    @Operation(summary = "Get one product by id", description = "Id format P-123. 404 if it does not exist. MCP tool: get_product.")
    @GetMapping("/products/{id}")
    public Product get(@PathVariable String id) {
        return service.find(id).orElseThrow(() -> new CatalogService.NotFoundException("Product " + id + " not found"));
    }

    @Operation(summary = "Create an order (side effect)", description = "Reserves stock. 422 if a business rule fails (e.g. insufficient stock). MCP tool: create_order.")
    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    public Order createOrder(@Valid @RequestBody CreateOrderRequest request) {
        return service.createOrder(request);
    }
}
