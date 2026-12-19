package ru.fastfood.web;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Rejects cross-site mutating browser requests when {@code Sec-Fetch-Site} is present.
 * Missing header is allowed so non-browser clients keep working. Origin/Host are not compared.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SecFetchSiteFilter extends OncePerRequestFilter {

	private static final Set<String> MUTATING_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
			throws ServletException, IOException {
		if (MUTATING_METHODS.contains(request.getMethod())) {
			String secFetchSite = request.getHeader("Sec-Fetch-Site");
			if (secFetchSite != null) {
				String normalized = secFetchSite.trim().toLowerCase(Locale.ROOT);
				if (!"same-origin".equals(normalized) && !"none".equals(normalized)) {
					response.sendError(HttpServletResponse.SC_FORBIDDEN);
					return;
				}
			}
		}
		filterChain.doFilter(request, response);
	}

}
