package eu.isygoit.api;

import eu.isygoit.constants.RestApiConstants;
import eu.isygoit.dto.response.AccountClaimsDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The interface Account claims controller api. Reserved to trusted services.
 */
public interface AccountClaimsServiceApi {

    /**
     * Gets the claims of an account.
     *
     * @param tenant   the tenant
     * @param userName the user name
     * @return the claims
     */
    @Operation(summary = "Get Account Claims Api",
            description = "Get Account Claims")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200",
                    description = "Api executed successfully",
                    content = {@Content(mediaType = "application/json",
                            schema = @Schema(implementation = AccountClaimsDto.class))})
    })
    @GetMapping(path = "/claims")
    ResponseEntity<AccountClaimsDto> getClaims(@RequestParam(name = RestApiConstants.TENANT_NAME) String tenant,
                                               @RequestParam(name = "userName") String userName);
}
