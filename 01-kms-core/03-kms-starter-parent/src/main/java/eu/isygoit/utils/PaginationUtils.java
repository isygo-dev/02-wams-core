package eu.isygoit.utils;

import eu.isygoit.exception.InvalidPaginationTokenException;

/**
 * Validation of the (numeric page index) pagination tokens returned by the list endpoints.
 */
public final class PaginationUtils {

    private PaginationUtils() {
    }

    /**
     * @param nextToken the token received from a previous page, or null/blank for the first page
     * @return the page index
     * @throws InvalidPaginationTokenException when the token is not a non-negative integer
     */
    public static int pageNumber(String nextToken) {
        if (nextToken == null || nextToken.isBlank()) {
            return 0;
        }
        try {
            int page = Integer.parseInt(nextToken.trim());
            if (page < 0) {
                throw new InvalidPaginationTokenException("Invalid pagination token");
            }
            return page;
        } catch (NumberFormatException e) {
            throw new InvalidPaginationTokenException("Invalid pagination token", e);
        }
    }
}
