package com.theskyc.nreader.settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.source.SourceId;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/** Coordinates durable account changes and exposes a read-only in-memory snapshot. */
public final class AccountRepository {
    private final AccountVault vault;
    @Nullable private final AccountDepartureHandler departureHandler;
    private final AtomicLong generation = new AtomicLong();
    private final Map<String, Long> accountRevisions = new HashMap<>();
    @Nullable private volatile AccountVault.State state;

    public AccountRepository(@NonNull AccountVault vault) {
        this(vault, null);
    }

    AccountRepository(@NonNull AccountVault vault, @Nullable AccountDepartureHandler departureHandler) {
        this.vault = vault;
        this.departureHandler = departureHandler;
    }

    interface AccountDepartureHandler {
        boolean beforeDeparture(@NonNull AccountVault.Account account, boolean clearCurrentIdentity) throws IOException;
    }

    public static final class CacheIdentityHistoryFullException extends IOException {
        CacheIdentityHistoryFullException() {
            super("Account cache identity history is full");
        }
    }

    @WorkerThread
    public synchronized void open() throws IOException {
        if (state != null) return;
        beginChange();
        try {
            state = vault.load();
        } finally {
            endChange();
        }
    }

    public boolean isOpen() {
        return state != null;
    }

    @Nullable public AccountVault.State snapshot() {
        return state;
    }

    /** Returns -1 while the active identity is changing or the vault is unopened. */
    public long identityGeneration() {
        long value = generation.get();
        return state == null || (value & 1) != 0 ? -1 : value;
    }

    /** Creates a durable local reference only for the currently verified account. */
    @WorkerThread
    @Nullable public synchronized String ensureArchiveBinding(long expectedGeneration) throws IOException {
        AccountVault.Account active = requireOpen().activeAccount();
        if (expectedGeneration < 0 || expectedGeneration != identityGeneration()
            || active == null || active.rejected || active.userId <= 0) return null;
        if (active.archiveBinding != null) return active.archiveBinding;
        String binding = java.util.UUID.randomUUID().toString().replace("-", "");
        state = vault.update(current -> {
            AccountVault.Account account = current.activeAccount();
            if (account == null || !account.id.equals(active.id) || account.type != active.type
                || account.userId != active.userId || account.rejected)
                throw new IOException("Account changed while preparing archive binding");
            if (account.archiveBinding != null) return current;
            return replace(current, account.withArchiveBinding(binding), false);
        });
        return state.activeAccount().archiveBinding;
    }

    @WorkerThread
    public synchronized void select(@Nullable String accountId) throws IOException {
        select(SourceId.NHENTAI, accountId);
    }

    @WorkerThread
    public synchronized void select(@NonNull SourceId sourceId, @Nullable String accountId) throws IOException {
        AccountVault.State current = requireOpen();
        if (Objects.equals(current.activeIds.get(sourceId), accountId)) return;
        AccountVault.Account selected = accountId == null ? null : find(current.accounts, accountId);
        if (accountId != null && (selected == null || !selected.sourceId.equals(sourceId)))
            throw new IOException("Account no longer exists for this source");
        transition(ignored -> withActiveAccount(ignored, sourceId, accountId));
    }

    /** A completed login must still belong to the identity generation that started it. */
    @WorkerThread
    public synchronized boolean putAndSelect(@NonNull AccountVault.Account account, long expectedGeneration)
        throws IOException {
        return putAccount(account, expectedGeneration, true);
    }

    @WorkerThread
    public synchronized boolean putAccount(@NonNull AccountVault.Account account, long expectedGeneration,
                                           boolean select) throws IOException {
        requireOpen();
        if (expectedGeneration < 0 || expectedGeneration != identityGeneration()) return false;
        transition(current -> {
            List<AccountVault.Account> accounts = new ArrayList<>(current.accounts);
            int index = indexOf(accounts, account.id);
            if (index < 0) accounts.add(account);
            else {
                AccountVault.Account existing = accounts.get(index);
                if (!existing.sourceId.equals(account.sourceId))
                    throw new IOException("Account identity cannot move between sources");
                accounts.set(index, preserveCacheIdentities(account, existing));
            }
            AccountVault.State next = AccountVault.State.withActiveAccounts(accounts, current.activeIds);
            return select ? withActiveAccount(next, account.sourceId, account.id) : next;
        });
        bumpAccountRevision(account.id);
        return true;
    }

    @WorkerThread
    public synchronized boolean putApiKeyAndSelect(@NonNull AccountVault.Account account,
                                                   @Nullable String targetId, long expectedGeneration)
        throws IOException {
        AccountVault.State current = requireOpen();
        if (expectedGeneration < 0 || expectedGeneration != identityGeneration()) return false;
        if (account.type != AccountVault.Type.API_KEY || account.userId <= 0 || account.rejected)
            throw new IOException("API key identity is unavailable");
        AccountVault.Account previous = find(current.accounts, targetId == null ? account.id : targetId);
        if (targetId != null && previous == null) throw new IOException("Account no longer exists");
        if (previous != null && !previous.sourceId.equals(account.sourceId))
            throw new IOException("Account identity cannot move between sources");
        if (previous != null && (previous.type != AccountVault.Type.API_KEY || previous.userId <= 0
            || previous.userId != account.userId)) throw new AuthSessionStore.AccountMismatchException();
        AccountVault.Account collision = find(current.accounts, account.id);
        if (collision != null && (collision.type != AccountVault.Type.API_KEY || collision.userId != account.userId))
            throw new AuthSessionStore.AccountMismatchException();
        transition(value -> {
            List<AccountVault.Account> accounts = new ArrayList<>(value.accounts);
            AccountVault.Account old = find(accounts, targetId == null ? account.id : targetId);
            AccountVault.Account existing = find(accounts, account.id);
            if (old != null && existing != null && old.archiveBinding != null && existing.archiveBinding != null
                && !old.archiveBinding.equals(existing.archiveBinding))
                throw new IOException("Account archive bindings conflict");
            List<String> identities = new ArrayList<>();
            if (old != null) {
                identities.addAll(old.retiredCacheIdentities);
                String oldIdentity = cacheIdentity(old);
                if (!oldIdentity.equals(cacheIdentity(account)) && !identities.contains(oldIdentity)) identities.add(oldIdentity);
            }
            if (existing != null) {
                for (String identity : existing.retiredCacheIdentities)
                    if (!identities.contains(identity)) identities.add(identity);
            }
            identities.remove(cacheIdentity(account));
            if (identities.size() > AccountVault.MAX_RETIRED_CACHE_IDENTITIES)
                throw new CacheIdentityHistoryFullException();
            AccountVault.Account replacement;
            try {
                replacement = account.withRetiredCacheIdentities(identities);
                AccountVault.Account bindingSource = old != null && old.archiveBinding != null ? old : existing;
                if (bindingSource != null) replacement = preserveArchiveBinding(replacement, bindingSource);
            } catch (IllegalArgumentException error) {
                throw new IOException("Unable to preserve account cache identities", error);
            }
            if (targetId != null) accounts.removeIf(item -> targetId.equals(item.id));
            int index = indexOf(accounts, account.id);
            if (index < 0) accounts.add(replacement);
            else accounts.set(index, replacement);
            java.util.Map<SourceId, String> activeIds = new java.util.LinkedHashMap<>(value.activeIds);
            activeIds.put(account.sourceId, account.id);
            return AccountVault.State.withActiveAccounts(accounts, activeIds);
        }, previous == null ? null : previous.id);
        return true;
    }

    @WorkerThread
    public synchronized void remove(@NonNull String accountId) throws IOException {
        AccountVault.State current = requireOpen();
        if (find(current.accounts, accountId) == null) return;
        transition(value -> {
            List<AccountVault.Account> accounts = new ArrayList<>(value.accounts);
            int index = indexOf(accounts, accountId);
            if (index >= 0) accounts.remove(index);
            java.util.Map<SourceId, String> activeIds = new java.util.LinkedHashMap<>(value.activeIds);
            activeIds.values().removeIf(accountId::equals);
            return AccountVault.State.withActiveAccounts(accounts, activeIds);
        });
        bumpAccountRevision(accountId);
    }

    @Nullable
    public synchronized AccountVault.Account account(@NonNull String accountId) {
        return state == null ? null : find(state.accounts, accountId);
    }

    public synchronized long accountRevision(@NonNull String accountId) {
        return account(accountId) == null ? -1 : accountRevisions.getOrDefault(accountId, 0L);
    }

    private void bumpAccountRevision(@NonNull String accountId) {
        accountRevisions.put(accountId, accountRevisions.getOrDefault(accountId, 0L) + 1);
    }

    @WorkerThread
    public synchronized boolean updateAccountSession(@NonNull String accountId, long revision,
            @NonNull String expectedRefresh, @NonNull String access, @NonNull String refresh,
            long accessExpiry, long refreshExpiry) throws IOException {
        AccountVault.Account account = account(accountId);
        if (account == null || accountRevision(accountId) != revision || account.rejected
            || account.type != AccountVault.Type.PASSWORD || !expectedRefresh.equals(account.refreshToken)) return false;
        AccountVault.Account replacement = new AccountVault.Account(account.sourceId, account.id, account.type, account.username,
            account.password, null, access, refresh, accessExpiry, refreshExpiry, false, account.userId,
            account.loginName, account.avatarUrl);
        state = vault.update(value -> replace(value, replacement));
        return true;
    }

    @WorkerThread
    public synchronized boolean invalidateAccountAccess(@NonNull String accountId, long revision,
                                                        @NonNull String expectedAccess) throws IOException {
        AccountVault.Account account = account(accountId);
        if (account == null || accountRevision(accountId) != revision || account.rejected
            || account.type != AccountVault.Type.PASSWORD || !expectedAccess.equals(account.accessToken)) return false;
        AccountVault.Account replacement = new AccountVault.Account(account.sourceId, account.id, account.type, account.username,
            account.password, null, null, account.refreshToken, 0, account.refreshExpiry, false, account.userId,
            account.loginName, account.avatarUrl);
        state = vault.update(value -> replace(value, replacement));
        return true;
    }

    @WorkerThread
    public synchronized boolean rejectAccountSession(@NonNull String accountId, long revision,
                                                     @NonNull String expectedRefresh) throws IOException {
        AccountVault.Account account = account(accountId);
        if (account == null || accountRevision(accountId) != revision || account.rejected
            || account.type != AccountVault.Type.PASSWORD || !expectedRefresh.equals(account.refreshToken)) return false;
        AccountVault.Account rejected = new AccountVault.Account(account.sourceId, account.id, account.type, account.username,
            account.password, null, account.accessToken, account.refreshToken, account.accessExpiry,
            account.refreshExpiry, true, account.userId, account.loginName, account.avatarUrl);
        transition(value -> replace(value, rejected));
        bumpAccountRevision(accountId);
        return true;
    }

    /** Discards a late refresh after a switch, including switching away and back. */
    @WorkerThread
    public synchronized boolean updateSession(@NonNull String accountId, long expectedGeneration,
                                              @NonNull String expectedRefreshToken,
                                              @NonNull String accessToken, @NonNull String refreshToken,
                                              long accessExpiry, long refreshExpiry) throws IOException {
        AccountVault.State current = requireOpen();
        AccountVault.Account account = current.activeAccount();
        if (expectedGeneration < 0 || expectedGeneration != identityGeneration() || account == null
            || !account.id.equals(accountId) || account.type != AccountVault.Type.PASSWORD
            || !expectedRefreshToken.equals(account.refreshToken)) return false;
        AccountVault.Account replacement = new AccountVault.Account(account.sourceId, account.id, account.type, account.username,
            account.password, null, accessToken, refreshToken, accessExpiry, refreshExpiry, false, account.userId,
            account.loginName, account.avatarUrl);
        state = vault.update(value -> replace(value, replacement));
        return true;
    }

    @WorkerThread
    public synchronized boolean invalidateAccess(@NonNull String accountId, long expectedGeneration,
                                                 @NonNull String expectedToken) throws IOException {
        AccountVault.Account account = requireOpen().activeAccount();
        if (expectedGeneration < 0 || expectedGeneration != identityGeneration() || account == null
            || account.type != AccountVault.Type.PASSWORD || !accountId.equals(account.id)
            || !expectedToken.equals(account.accessToken)) return false;
        AccountVault.Account replacement = new AccountVault.Account(account.sourceId, account.id, account.type, account.username,
            account.password, null, null, account.refreshToken, 0, account.refreshExpiry, account.rejected, account.userId,
            account.loginName, account.avatarUrl);
        state = vault.update(value -> replace(value, replacement));
        return true;
    }

    @WorkerThread
    public synchronized boolean reject(@NonNull String accountId, long expectedGeneration) throws IOException {
        AccountVault.State current = requireOpen();
        AccountVault.Account account = current.activeAccount();
        if (expectedGeneration < 0 || expectedGeneration != identityGeneration()
            || account == null || !account.id.equals(accountId)) return false;
        if (account.rejected) return true;
        AccountVault.Account rejected = new AccountVault.Account(account.sourceId, account.id, account.type, account.username,
            account.password, account.apiKey, account.accessToken, account.refreshToken,
            account.accessExpiry, account.refreshExpiry, true, account.userId, account.loginName, account.avatarUrl);
        transition(value -> replace(value, rejected));
        bumpAccountRevision(accountId);
        return true;
    }

    @WorkerThread
    public synchronized boolean updateProfile(@NonNull String accountId, long expectedGeneration,
                                              long userId, @NonNull String username,
                                              @Nullable String avatarUrl) throws IOException {
        AccountVault.Account account = requireOpen().activeAccount();
        if (expectedGeneration < 0 || expectedGeneration != identityGeneration()
            || account == null || !account.id.equals(accountId) || userId <= 0) return false;
        if (account.userId > 0 && account.userId != userId) {
            reject(accountId, expectedGeneration);
            return false;
        }
        AccountVault.Account replacement = new AccountVault.Account(account.sourceId, account.id, account.type, username,
            account.password, account.apiKey, account.accessToken, account.refreshToken,
            account.accessExpiry, account.refreshExpiry, account.rejected, userId, account.loginName, avatarUrl);
        state = vault.update(value -> replace(value, replacement));
        return true;
    }

    private void transition(AccountVault.Update update) throws IOException {
        transition(update, null);
    }

    private void transition(AccountVault.Update update, @Nullable String continuingAccountId) throws IOException {
        beginChange();
        try {
            state = vault.update(current -> {
                AccountVault.State next = update.apply(current);
                AccountVault.Account previous = current.activeAccount(SourceId.NHENTAI);
                if (departureHandler != null && previous != null
                    && !Objects.equals(current.activeIds.get(SourceId.NHENTAI), next.activeIds.get(SourceId.NHENTAI))
                    && !Objects.equals(previous.id, continuingAccountId)) {
                    List<String> owned = new ArrayList<>(previous.retiredCacheIdentities);
                    boolean clearCurrentIdentity = true;
                    String previousIdentity = cacheIdentity(previous);
                    for (AccountVault.Account other : current.accounts) {
                        if (!other.id.equals(previous.id)) {
                            owned.remove(cacheIdentity(other));
                            owned.removeAll(other.retiredCacheIdentities);
                            if (other.retiredCacheIdentities.contains(previousIdentity)
                                || cacheIdentity(other).equals(previousIdentity)) clearCurrentIdentity = false;
                        }
                    }
                    for (AccountVault.Account other : next.accounts) {
                        if (!other.id.equals(previous.id)) {
                            owned.remove(cacheIdentity(other));
                            owned.removeAll(other.retiredCacheIdentities);
                            if (other.retiredCacheIdentities.contains(previousIdentity)
                                || cacheIdentity(other).equals(previousIdentity)) clearCurrentIdentity = false;
                        }
                    }
                    if (departureHandler.beforeDeparture(previous.withRetiredCacheIdentities(owned), clearCurrentIdentity)) {
                        AccountVault.Account retained = find(next.accounts, previous.id);
                        if (retained != null && !owned.isEmpty()) {
                            List<String> remaining = new ArrayList<>(retained.retiredCacheIdentities);
                            remaining.removeAll(owned);
                            next = replace(next, retained.withRetiredCacheIdentities(remaining), false);
                        }
                    }
                }
                return next;
            });
        } finally {
            endChange();
        }
    }

    private void beginChange() {
        AuthStore.beginIdentityChange();
        generation.incrementAndGet();
    }

    private void endChange() {
        generation.incrementAndGet();
        AuthStore.endIdentityChange();
    }

    @NonNull private AccountVault.State requireOpen() throws IOException {
        AccountVault.State current = state;
        if (current == null) throw new IOException("Account vault is unavailable");
        return current;
    }

    private static AccountVault.State replace(AccountVault.State state, AccountVault.Account account) throws IOException {
        return replace(state, account, true);
    }

    private static AccountVault.State replace(AccountVault.State state, AccountVault.Account account,
                                               boolean preserveIdentities) throws IOException {
        List<AccountVault.Account> accounts = new ArrayList<>(state.accounts);
        int index = indexOf(accounts, account.id);
        if (index < 0) throw new IOException("Account no longer exists");
        accounts.set(index, preserveIdentities ? preserveCacheIdentities(account, accounts.get(index)) : account);
        return AccountVault.State.withActiveAccounts(accounts, state.activeIds);
    }

    private static AccountVault.State withActiveAccount(AccountVault.State state, SourceId sourceId,
                                                        @Nullable String accountId) {
        java.util.Map<SourceId, String> activeIds = new java.util.LinkedHashMap<>(state.activeIds);
        if (accountId == null) activeIds.remove(sourceId);
        else activeIds.put(sourceId, accountId);
        return AccountVault.State.withActiveAccounts(state.accounts, activeIds);
    }

    private static AccountVault.Account preserveCacheIdentities(AccountVault.Account account, AccountVault.Account old) {
        account = preserveArchiveBinding(account, old);
        if (account.type != AccountVault.Type.API_KEY || old.type != AccountVault.Type.API_KEY
            || old.retiredCacheIdentities.isEmpty()) return account;
        return account.withRetiredCacheIdentities(old.retiredCacheIdentities);
    }

    private static AccountVault.Account preserveArchiveBinding(AccountVault.Account account, AccountVault.Account old) {
        if (old.archiveBinding != null && old.type == account.type && old.userId > 0 && old.userId == account.userId)
            return account.withArchiveBinding(old.archiveBinding);
        return account.withArchiveBinding(null);
    }

    private static String cacheIdentity(AccountVault.Account account) {
        return account.type == AccountVault.Type.API_KEY
            ? ApiAuthInterceptor.fingerprint(account.apiKey) : account.id;
    }

    private static int indexOf(List<AccountVault.Account> accounts, String id) {
        for (int i = 0; i < accounts.size(); i++) if (accounts.get(i).id.equals(id)) return i;
        return -1;
    }

    @Nullable private static AccountVault.Account find(List<AccountVault.Account> accounts, String id) {
        int index = indexOf(accounts, id);
        return index < 0 ? null : accounts.get(index);
    }
}
