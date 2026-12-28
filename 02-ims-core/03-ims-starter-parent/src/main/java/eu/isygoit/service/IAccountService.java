package eu.isygoit.service;

import eu.isygoit.com.rest.controller.impl.tenancy.IImageTenantServiceOperations;
import eu.isygoit.com.rest.service.tenancy.ICrudTenantServiceOperations;
import eu.isygoit.dto.common.RequestContextDto;
import eu.isygoit.dto.data.*;
import eu.isygoit.dto.request.AuthenticationContextRequest;
import eu.isygoit.dto.request.AuthenticationRequestDto;
import eu.isygoit.dto.response.UserAccountDto;
import eu.isygoit.dto.response.UserContext;
import eu.isygoit.enums.IEnumEnabledBinaryStatus;
import eu.isygoit.enums.IEnumLanguage;
import eu.isygoit.enums.IEnumSharedStatType;
import eu.isygoit.enums.QrLoginStatus;
import eu.isygoit.exception.AccountNotFoundException;
import eu.isygoit.model.Account;
import eu.isygoit.model.Application;
import eu.isygoit.model.ConnectionTracking;
import jakarta.transaction.NotSupportedException;

import java.util.List;
import java.util.Optional;

/**
 * The interface Account service.
 */
public interface IAccountService extends ICrudTenantServiceOperations<Long, Account>, IImageTenantServiceOperations<Long, Account> {

    /**
     * Saves the personal information a user edited on their own account (names, email, phone, country, language,
     * address and contacts) in one transaction. Only these fields are written; everything else on the account is
     * left untouched.
     *
     * @param tenant   tenant of the connected user
     * @param userName code of the connected user
     * @param request  the values sent by the user (only the editable fields are read)
     * @return the saved account
     */
    Account updateProfile(String tenant, String userName, eu.isygoit.dto.data.AccountDto request);

    /**
     * Find by tenant and user name account.
     *
     * @param tenant   the tenant
     * @param userName the user name
     * @return the account
     */
    Account findByTenantAndUserName(String tenant /*senderTenant*/, String userName);

    /**
     * Gets the admin flag and the authorities of an account from the identity store.
     *
     * @param tenant   the tenant
     * @param userName the user name (account code)
     * @return the claims
     */
    eu.isygoit.dto.response.AccountClaimsDto getClaims(String tenant, String userName);

    /**
     * Find distinct allowed tools by tenant and username list.
     *
     * @param tenant   the tenant
     * @param userName the username
     * @return the list
     */
    List<Application> findDistinctAllowedToolsByTenantAndUserName(String tenant /*senderTenant*/, String userName);

    /**
     * Update account admin status account.
     *
     * @param id        the id
     * @param newStatus the new status
     * @return the account
     */
    Account updateAccountAdminStatus(Long id, IEnumEnabledBinaryStatus.Types newStatus);

    /**
     * Update account is admin account.
     *
     * @param id        the id
     * @param newStatus the new status
     * @return the account
     */
    Account updateAccountIsAdmin(Long id, boolean newStatus);

    /**
     * Find emails by tenant list.
     *
     * @param tenant the tenant
     * @return the list
     */
    List<String> findEmailsByTenant(String tenant /*senderTenant*/);

    /**
     * Build allowed tools list.
     *
     * @param account the account
     * @param token   the token
     * @return the list
     */
    List<ApplicationDto> buildAllowedTools(Account account, String token);


    /**
     * Gets min info by tenant.
     *
     * @param tenant the tenant
     * @return the min info by tenant
     * @throws NotSupportedException the not supported exception
     */
    List<MinAccountDto> getMinInfoByTenant(String tenant /*senderTenant*/) throws NotSupportedException;


    /**
     * Gets authentication type.
     *
     * @param authenticationContextRequest the account auth type request
     * @return the authentication type
     * @throws AccountNotFoundException the account not found exception
     */
    UserContext resolveAuthContext(AuthenticationContextRequest authenticationContextRequest) throws AccountNotFoundException;

    String createQrLoginChallenge(String tenant, String userName);

    QrLoginStatus getQrLoginChallengeStatus(String challengeId);

    QrLoginStatus approveQrLoginChallenge(String challengeId, String scannerTenant, String scannerUser);

    Optional<AuthenticationRequestDto> completeQrLoginChallenge(String challengeId);

    /**
     * Switch auth type boolean.
     *
     * @param authenticationContextRequest the account auth type request
     * @return the boolean
     * @throws AccountNotFoundException the account not found exception
     */
    boolean switchAuthType(String tenant /*senderTenant*/, AuthenticationContextRequest authenticationContextRequest) throws AccountNotFoundException;

    /**
     * Update language account.
     *
     * @param id       the id
     * @param language the language
     * @return the account
     */
    Account updateLanguage(Long id, IEnumLanguage.Types language);

    /**
     * Gets by tenant.
     *
     * @param tenant the tenant
     * @return the by tenant
     */
    List<Account> getByTenant(String tenant /*senderTenant*/);

    /**
     * Check if application allowed boolean.
     *
     * @param tenant      the tenant
     * @param userName    the user name
     * @param application the application
     * @return the boolean
     */
    boolean checkIfApplicationAllowed(String tenant /*senderTenant*/, String userName, String application);

    /**
     * Track user connections.
     *
     * @param tenant             the tenant
     * @param userName           the user name
     * @param connectionTracking the connection tracking
     */
    void trackUserConnections(String tenant /*senderTenant*/, String userName, ConnectionTracking connectionTracking);

    /**
     * Chat accounts by tenant list.
     *
     * @param tenant the tenant
     * @return the list
     */
    List<Account> chatAccountsByTenant(String tenant /*senderTenant*/);

    /**
     * Resend creation email boolean.
     *
     * @param id the id
     * @return the boolean
     */
    boolean resendCreationEmail(String tenant /*senderTenant*/, Long id);

    /**
     * Gets global statistics.
     *
     * @param statType       the stat type
     * @param requestContext the request context
     * @return the global statistics
     */
    AccountGlobalStatDto getGlobalStatistics(IEnumSharedStatType.Types statType, RequestContextDto requestContext);

    /**
     * Gets object statistics.
     *
     * @param code the code
     * @return the object statistics
     */
    AccountStatDto getObjectStatistics(String code);

    /**
     * Stat get confirmed resume accounts count long.
     *
     * @param requestContext the request context
     * @return the long
     */
    Long stat_GetConfirmedResumeAccountsCount(RequestContextDto requestContext);

    /**
     * Stat get confirmed employee accounts count long.
     *
     * @param requestContext the request context
     * @return the long
     */
    Long stat_GetConfirmedEmployeeAccountsCount(RequestContextDto requestContext);

    /**
     * Create tenant admin account.
     *
     * @param tenant the tenant
     * @param admin  the admin
     * @return the account
     */
    Account createTenantAdmin(String tenant /*senderTenant*/, TenantAdminDto admin);

    /**
     * Gets authentication data.
     *
     * @param email the email
     * @return the authentication data
     * @throws AccountNotFoundException the account not found exception
     */
    List<UserAccountDto> getAvailableEmailAccounts(String email) throws AccountNotFoundException;

    Optional<Account> findByEmail(String tenant, String email);
}
