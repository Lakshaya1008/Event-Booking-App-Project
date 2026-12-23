package com.event.tickets.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import com.event.tickets.exceptions.InvalidInputException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
@Slf4j
public class PageableSizeValidator implements HandlerMethodArgumentResolver {

    @Value("${spring.data.web.pageable.max-page-size:50}")
    private int maxPageSize;

    @Value("${spring.data.web.pageable.default-page-size:20}")
    private int defaultPageSize;

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType().equals(Pageable.class);
    }

    @Override
    public Object resolveArgument(
            MethodParameter parameter,
            ModelAndViewContainer mavContainer,
            NativeWebRequest webRequest,
            WebDataBinderFactory binderFactory) throws Exception {

        // Get the requested size from query parameter
        String sizeParam = webRequest.getParameter("size");
        String pageParam = webRequest.getParameter("page");

        int requestedSize = defaultPageSize;
        int pageNumber = 0;

        if (sizeParam != null) {
            try {
                requestedSize = Integer.parseInt(sizeParam);
            } catch (NumberFormatException e) {
                log.warn("Invalid page size parameter: {}", sizeParam);
                requestedSize = defaultPageSize;
            }
        }

        if (pageParam != null) {
            try {
                pageNumber = Integer.parseInt(pageParam);
            } catch (NumberFormatException e) {
                log.warn("Invalid page number parameter: {}", pageParam);
                pageNumber = 0;
            }
        }

        if (requestedSize < 1) {
            requestedSize = defaultPageSize;
        }
        if (pageNumber < 0) {
            pageNumber = 0;
        }

        if (requestedSize > maxPageSize) {
            log.warn(
                    "FIX #11 AUDIT: Page size exceeded limit. "
                    + "Requested: {}, Max: {}, Path: {}, Client IP: {}",
                    requestedSize,
                    maxPageSize,
                    webRequest.getDescription(false),
                    resolveClientIdentifier(webRequest)
            );
            requestedSize = maxPageSize;
        }

        Sort sort = resolveSort(webRequest.getParameterValues("sort"), sortableFields(parameter));
        return PageRequest.of(pageNumber, requestedSize, sort);
    }

    /** Only listed fields: any other name would fail in the database or reveal the order of a hidden field. */
    private static Set<String> sortableFields(MethodParameter parameter) {
        Set<String> fields = new HashSet<>(Set.of("id", "createdAt"));
        SortableBy sortableBy = parameter.getParameterAnnotation(SortableBy.class);
        if (sortableBy != null) {
            fields.addAll(List.of(sortableBy.value()));
        }
        return fields;
    }

    private Sort resolveSort(String[] sortParams, Set<String> sortableFields) {
        if (sortParams == null || sortParams.length == 0) {
            return Sort.unsorted();
        }

        List<Sort.Order> orders = new ArrayList<>();
        for (String rawSort : sortParams) {
            if (rawSort == null || rawSort.isBlank()) {
                continue;
            }

            String[] parts = rawSort.split(",");
            String property = parts[0].trim();
            if (property.isEmpty()) {
                continue;
            }

            if (!sortableFields.contains(property)) {
                throw new InvalidInputException("You can't sort by this field.");
            }

            Sort.Direction direction = Sort.Direction.ASC;
            if (parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim())) {
                direction = Sort.Direction.DESC;
            }
            orders.add(new Sort.Order(direction, property));
        }

        return orders.isEmpty() ? Sort.unsorted() : Sort.by(orders);
    }

    private String resolveClientIdentifier(NativeWebRequest webRequest) {
        String forwardedFor = webRequest.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return forwardedFor.split(",")[0].trim();
        }
        String remoteAddr = webRequest.getHeader("X-Real-IP");
        return (remoteAddr != null && !remoteAddr.isBlank()) ? remoteAddr : "unknown";
    }
}

