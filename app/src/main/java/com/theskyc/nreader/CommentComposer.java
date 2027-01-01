package com.theskyc.nreader;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.BidiFormatter;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.bumptech.glide.RequestManager;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.color.MaterialColors;
import com.theskyc.nreader.api.ApiRateLimitException;
import com.theskyc.nreader.api.comments.CommentMutationClient;
import com.theskyc.nreader.api.comments.Comment;
import com.theskyc.nreader.components.activities.AccountReauthCoordinator;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.views.TurnstileDialog;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.loginapi.NhentaiLoginApi;
import com.theskyc.nreader.loginapi.PowSolver;
import com.theskyc.nreader.settings.AccountRepository;
import com.theskyc.nreader.settings.AccountRuntime;
import com.theskyc.nreader.settings.AccountSessionException;
import com.theskyc.nreader.settings.AccountVault;
import com.theskyc.nreader.settings.AuthSessionStore;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.utility.LocalizedDateTime;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

final class CommentComposer {
    static final int LOGIN_REQUEST = 7931;
    private static final String PREFERENCES = "CommentIdentity";
    private static final String ACCOUNT = "account";
    private static final String DEFAULT_CHECKED = "default_checked";
    private static final String BROWSING_KNOWN = "browsing_known";
    private static final String BROWSING_ACCOUNT = "browsing_account";
    private static final String FEEDBACK_KEY = "comment-composer";
    private static final int MIN_COMMENT_LENGTH = 10;
    private static final int MAX_COMMENT_LENGTH = 1000;
    private final GalleryActivity activity;
    private final int galleryId;
    private final Consumer<Comment> published;
    private final Consumer<Comment> deleted;
    private final View identity;
    private final View chevron;
    private final View card;
    private final TextView entryAction;
    private final Button send;
    private final EditText input;
    private final ImageView avatar;
    private final SharedPreferences preferences;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Bundle drafts;
    private final Bundle uncertain;
    private final Runnable observer;
    @Nullable private volatile String selected;
    @Nullable private String reauthenticate;
    private long reauthenticateRevision = -1;
    private boolean forceSelection;
    private boolean focusAfterLogin;
    @Nullable private Dialog verification;
    @Nullable private NhentaiLoginApi.CancelHandle verificationRequest;
    @Nullable private CommentMutationClient mutation;
    private volatile AtomicBoolean cancelled = new AtomicBoolean();
    private boolean busy;
    private volatile boolean destroyed;
    private boolean changingText;
    private boolean dispatched;
    private boolean deleting;
    @Nullable private String operationAccount;
    private long operationRevision;
    @Nullable private String browsingAccount;
    private boolean browsingKnown;
    private volatile long attempt;

    CommentComposer(GalleryActivity activity, int galleryId, @Nullable Bundle state,
                    Consumer<Comment> published, Consumer<Comment> deleted) {
        this.activity = activity;
        observer = () -> activity.runOnUiThread(this::render);
        this.galleryId = galleryId;
        this.published = published;
        this.deleted = deleted;
        identity = activity.findViewById(R.id.comment_identity);
        chevron = activity.findViewById(R.id.comment_account_chevron);
        card = activity.findViewById(R.id.comment_input_card);
        entryAction = activity.findViewById(R.id.comment_entry_action);
        send = activity.findViewById(R.id.comment_send);
        input = activity.findViewById(R.id.comment_input);
        avatar = activity.findViewById(R.id.comment_account_avatar);
        preferences = activity.getSharedPreferences(PREFERENCES, Activity.MODE_PRIVATE);
        browsingKnown = preferences.getBoolean(BROWSING_KNOWN, false);
        browsingAccount = preferences.getString(BROWSING_ACCOUNT, null);
        selected = state == null ? preferences.getString(ACCOUNT, null) : state.getString("commentAccount");
        reauthenticate = state == null ? null : state.getString("commentReauthenticate");
        reauthenticateRevision = state == null ? -1 : state.getLong("commentReauthenticateRevision", -1);
        forceSelection = state != null && state.getBoolean("commentForceSelection");
        focusAfterLogin = state != null && state.getBoolean("commentFocusAfterLogin");
        Bundle savedDrafts = state == null ? null : state.getBundle("commentDrafts");
        drafts = savedDrafts == null ? new Bundle() : savedDrafts;
        Bundle savedUncertain = state == null ? null : state.getBundle("commentUncertain");
        uncertain = savedUncertain == null ? new Bundle() : savedUncertain;
        if (state != null && state.getBoolean("commentDispatched")) {
            String pendingAccount = state.getString("commentOperationAccount");
            if (pendingAccount != null) uncertain.putBoolean(pendingAccount, true);
        }
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (!changingText && selected != null) drafts.putString(selected, s.toString());
                send.setEnabled(!busy && !s.toString().trim().isEmpty());
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        identity.setOnClickListener(view -> chooseAccount(keyboardVisible()));
        send.setOnClickListener(view -> begin());
        showDraft();
        AuthStore.observeIdentityChanges(observer);
        render();
    }

    void save(Bundle out) {
        out.putString("commentAccount", selected);
        out.putString("commentReauthenticate", reauthenticate);
        out.putLong("commentReauthenticateRevision", reauthenticateRevision);
        out.putBoolean("commentForceSelection", forceSelection);
        out.putBoolean("commentFocusAfterLogin", focusAfterLogin);
        out.putBundle("commentDrafts", new Bundle(drafts));
        out.putBundle("commentUncertain", new Bundle(uncertain));
        out.putBoolean("commentDispatched", dispatched && !deleting);
        out.putString("commentOperationAccount", operationAccount);
        if (busy) {
            boolean wasDispatched = dispatched;
            attempt++;
            cancelled.set(true);
            if (verificationRequest != null) verificationRequest.cancel();
            if (mutation != null) mutation.cancel();
            if (verification != null) verification.dismiss();
            busy = false;
            dispatched = false;
            if (wasDispatched) {
                if (!deleting && operationAccount != null) uncertain.putBoolean(operationAccount, true);
                showStatus(unknownStatus());
            } else FeedbackCenter.cancel(activity, FEEDBACK_KEY);
            render();
        }
    }

    void destroy() {
        destroyed = true;
        attempt++;
        cancelled.set(true);
        if (verificationRequest != null) verificationRequest.cancel();
        if (mutation != null) mutation.cancel();
        if (verification != null) verification.dismiss();
        FeedbackCenter.cancel(activity, FEEDBACK_KEY);
        AuthStore.removeIdentityObserver(observer);
        worker.shutdownNow();
    }

    void onLoginResult(int result, @Nullable Intent data) {
        boolean focus = focusAfterLogin;
        focusAfterLogin = false;
        if (result == Activity.RESULT_OK && data != null) {
            String id = data.getStringExtra(AccountLoginActivity.EXTRA_ACCOUNT_ID);
            if (id != null) {
                reauthenticate = null;
                select(id);
                if (focus) focusEditor();
            }
        }
        if (forceSelection && selectedAccount() != null) showStatus(R.string.comment_choose_after_sign_in);
        render();
    }

    @Nullable private AccountVault.Account selectedAccount() {
        AccountRepository repository = AccountRuntime.repository();
        AccountVault.Account account = repository == null || selected == null ? null : repository.account(selected);
        return account != null && account.type == AccountVault.Type.PASSWORD ? account : null;
    }

    private boolean usable(@Nullable AccountVault.Account account) {
        return account != null && !account.rejected && account.refreshToken != null
            && account.refreshExpiry > System.currentTimeMillis();
    }

    void render() {
        if (destroyed || activity.isFinishing() || activity.isDestroyed()) return;
        AccountRepository repository = AccountRuntime.repository();
        AccountVault.Account account = selectedAccount();
        if (repository != null && repository.isOpen()) {
            String active = repository.snapshot().activeId;
            if (browsingKnown && browsingAccount != null && active == null) {
                selected = null;
                forceSelection = true;
                account = null;
                preferences.edit().remove(ACCOUNT).putBoolean(DEFAULT_CHECKED, true).apply();
                cancelForIdentityChange();
                showDraft();
            }
            browsingAccount = active;
            browsingKnown = true;
            preferences.edit().putBoolean(BROWSING_KNOWN, true).putString(BROWSING_ACCOUNT, active).apply();
            if (busy && operationAccount != null
                && repository.accountRevision(operationAccount) != operationRevision) cancelForIdentityChange();
            if (usable(account) && account.id.equals(reauthenticate) && reauthenticateRevision >= 0
                && repository.accountRevision(account.id) != reauthenticateRevision) {
                reauthenticate = null;
                FeedbackCenter.cancel(activity, FEEDBACK_KEY);
            }
        }
        if (selected != null && account == null && repository != null && repository.isOpen()) {
            selected = null;
            forceSelection = true;
            preferences.edit().remove(ACCOUNT).putBoolean(DEFAULT_CHECKED, true).apply();
            cancelForIdentityChange();
            showDraft();
        }
        if (selected == null && repository != null && repository.isOpen()
            && !preferences.getBoolean(DEFAULT_CHECKED, false)) {
            AccountVault.Account active = repository.snapshot().activeAccount();
            preferences.edit().putBoolean(DEFAULT_CHECKED, true).apply();
            if (usable(active) && active.type == AccountVault.Type.PASSWORD) {
                selected = active.id;
                preferences.edit().putString(ACCOUNT, selected).apply();
                showDraft();
                account = active;
            }
        }
        boolean available = usable(account) && !account.id.equals(reauthenticate);
        boolean ready = repository != null && repository.isOpen();
        boolean canChoose = ready && repository.snapshot().accounts.stream()
            .anyMatch(saved -> saved.type == AccountVault.Type.PASSWORD);
        loadAvatar(avatar, account);
        chevron.setVisibility(canChoose ? View.VISIBLE : View.GONE);
        BidiFormatter bidi = BidiFormatter.getInstance(identity.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
        identity.setContentDescription(account == null ? activity.getString(R.string.comment_select_title)
            : activity.getString(R.string.comment_switch_account, bidi.unicodeWrap(account.username)));
        identity.setImportantForAccessibility(canChoose ? View.IMPORTANT_FOR_ACCESSIBILITY_YES
            : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        identity.setClickable(canChoose && !busy);
        identity.setFocusable(canChoose && !busy);
        identity.setEnabled(canChoose && !busy);

        int entryLabel = !ready ? AccountRuntime.openError() == null
            ? R.string.accounts_loading : R.string.account_storage_error
            : account != null ? R.string.comment_sign_in_again
                : canChoose ? R.string.comment_select_title : R.string.comment_choose_account;
        entryAction.setText(entryLabel);
        entryAction.setVisibility(available ? View.GONE : View.VISIBLE);
        String currentAccount = account == null ? null : account.id;
        View.OnClickListener open = view -> {
            if (currentAccount != null) reauthenticate(currentAccount);
            else chooseAccount(true);
        };
        boolean wholeRow = ready && !canChoose && !busy;
        card.setOnClickListener(wholeRow ? open : null);
        card.setClickable(wholeRow);
        card.setFocusable(wholeRow);
        card.setContentDescription(wholeRow ? activity.getText(entryLabel) : null);
        entryAction.setImportantForAccessibility(wholeRow ? View.IMPORTANT_FOR_ACCESSIBILITY_NO
            : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        entryAction.setOnClickListener(ready && canChoose && !busy ? open : null);
        entryAction.setClickable(ready && canChoose && !busy);
        entryAction.setFocusable(ready && canChoose && !busy);
        input.setVisibility(available ? View.VISIBLE : View.GONE);
        send.setVisibility(available ? View.VISIBLE : View.GONE);
        input.setEnabled(!busy);
        send.setEnabled(!busy && !input.getText().toString().trim().isEmpty());
        activity.updateCommentActions();
    }

    private void loadAvatar(ImageView view, @Nullable AccountVault.Account account) {
        view.setClipToOutline(true);
        Drawable placeholder = AppCompatResources.getDrawable(activity, R.drawable.ic_person);
        if (placeholder != null) {
            placeholder = DrawableCompat.wrap(placeholder.mutate());
            DrawableCompat.setTint(placeholder,
                MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurfaceVariant));
        }
        String url = account == null ? null : NhentaiLoginApi.accountAvatarUrl(account.avatarUrl, account.userId);
        RequestManager images = GlideX.with(view);
        if (url != null && images != null) {
            images.load(url).placeholder(placeholder).error(placeholder).circleCrop().into(view);
        } else {
            if (images != null) images.clear(view);
            view.setImageDrawable(placeholder);
        }
    }

    private boolean keyboardVisible() {
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(input);
        return insets != null && insets.isVisible(WindowInsetsCompat.Type.ime());
    }

    private void focusEditor() {
        input.post(() -> {
            if (destroyed || !input.isShown() || !input.isEnabled()) return;
            input.requestFocus();
            WindowInsetsControllerCompat controller = ViewCompat.getWindowInsetsController(input);
            if (controller != null) controller.show(WindowInsetsCompat.Type.ime());
        });
    }

    private void cancelForIdentityChange() {
        if (!busy) return;
        attempt++;
        cancelled.set(true);
        if (verificationRequest != null) verificationRequest.cancel();
        if (mutation != null) mutation.cancel();
        if (verification != null) verification.dismiss();
        if (dispatched && !deleting && operationAccount != null) uncertain.putBoolean(operationAccount, true);
        AccountVault.Account account = selectedAccount();
        boolean expired = account != null && account.id.equals(operationAccount) && !usable(account);
        showStatus(expired || !dispatched ? R.string.comment_session_expired : unknownStatus());
        busy = false;
        dispatched = false;
    }

    private void showDraft() {
        changingText = true;
        input.setText(selected == null ? "" : drafts.getString(selected, ""));
        changingText = false;
        showUncertainFeedback();
    }

    void showUncertainFeedback() {
        if (!busy && selected != null && uncertain.getBoolean(selected, false)) showStatus(R.string.comment_unknown);
    }

    private void select(String accountId) {
        selected = accountId;
        forceSelection = false;
        preferences.edit().putString(ACCOUNT, accountId).putBoolean(DEFAULT_CHECKED, true).apply();
        showDraft();
        if (!uncertain.getBoolean(accountId, false)) FeedbackCenter.cancel(activity, FEEDBACK_KEY);
        render();
    }

    long postingUserId() {
        AccountVault.Account account = selectedAccount();
        return account == null ? -1 : account.userId;
    }

    long currentUserId() {
        AccountVault.Account account = selectedAccount();
        return usable(account) && !account.id.equals(reauthenticate) ? account.userId : -1;
    }

    void delete(Comment comment) {
        AccountVault.Account account = selectedAccount();
        AccountRepository repository = AccountRuntime.repository();
        if (busy || !usable(account) || repository == null || account.userId != comment.getPosterId()) return;
        String accountId = account.id;
        long revision = repository.accountRevision(accountId);
        new MaterialAlertDialogBuilder(activity).setMessage(R.string.comment_delete_confirm)
            .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.comment_delete, (dialog, which) -> {
                long currentAttempt = ++attempt;
                cancelled = new AtomicBoolean();
                if (!isCurrent(currentAttempt, accountId, revision)) return;
                busy = true;
                deleting = true;
                operationAccount = accountId;
                operationRevision = revision;
                dispatched = true;
                showStatus(R.string.comment_deleting);
                render();
                mutation = new CommentMutationClient(activity, accountId, revision,
                    () -> isCurrent(currentAttempt, accountId, revision));
                CommentMutationClient client = mutation;
                worker.execute(() -> {
                    try {
                        CommentMutationClient.Result result = client.delete(comment.getId());
                        post(currentAttempt, () -> {
                            if (result.status == 401) requireSignIn(accountId);
                            if (!result.confirmed && result.status == 429)
                                finishRateLimitedAttempt(currentAttempt, result.retryAfterMillis);
                            else finishAttempt(currentAttempt, result.confirmed ? R.string.comment_deleted
                                : errorForStatus(result.status));
                            if (result.confirmed) deleted.accept(comment);
                        });
                    } catch (IOException | RuntimeException exception) {
                        post(currentAttempt, () -> finishMutationFailure(currentAttempt, accountId, exception));
                    }
                });
            }).show();
    }

    private void chooseAccount(boolean focus) {
        AccountRepository repository = AccountRuntime.repository();
        AccountVault.State state = repository == null ? null : repository.snapshot();
        if (state == null) return;
        List<AccountVault.Account> accounts = new ArrayList<>();
        for (AccountVault.Account account : state.accounts) {
            if (account.type != AccountVault.Type.PASSWORD) continue;
            accounts.add(account);
        }
        if (accounts.isEmpty()) {
            login(null, focus);
            return;
        }
        ArrayAdapter<AccountVault.Account> rows = new ArrayAdapter<>(activity, R.layout.item_comment_account, accounts) {
            @NonNull @Override
            public View getView(int position, @Nullable View recycled, @NonNull ViewGroup parent) {
                View row = recycled == null ? activity.getLayoutInflater()
                    .inflate(R.layout.item_comment_account, parent, false) : recycled;
                AccountVault.Account account = accounts.get(position);
                CheckedTextView label = row.findViewById(R.id.comment_account_label);
                label.setText(usable(account) && !account.id.equals(reauthenticate) ? account.username
                    : activity.getString(R.string.comment_expired, account.username));
                label.setChecked(account.id.equals(selected));
                loadAvatar(row.findViewById(R.id.comment_account_avatar), account);
                return row;
            }
        };
        boolean restoreKeyboard = keyboardVisible();
        Dialog picker = new MaterialAlertDialogBuilder(activity).setTitle(R.string.comment_select_title)
            .setAdapter(rows, (dialog, which) -> {
                AccountVault.Account account = repository.account(accounts.get(which).id);
                if (account == null) return;
                if (usable(account) && !account.id.equals(reauthenticate)) {
                    select(account.id);
                    if (focus) focusEditor();
                } else login(account.id, focus);
            }).setNeutralButton(R.string.comment_add_account, (dialog, which) -> login(null, focus))
            .setNegativeButton(R.string.cancel, (dialog, which) -> {
                if (restoreKeyboard) focusEditor();
            }).create();
        picker.setOnCancelListener(dialog -> {
            if (restoreKeyboard) focusEditor();
        });
        if (picker.getWindow() != null) {
            picker.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED);
        }
        picker.show();
    }

    void reauthenticate(@Nullable String id) {
        if (id == null || !id.equals(selected)) return;
        if (id.equals(AuthSessionStore.storedIdentity(activity)) && AuthSessionStore.identity(activity) == null
            && AccountReauthCoordinator.open(activity)) return;
        login(id, true);
    }

    private void login(@Nullable String id, boolean focus) {
        Intent intent = new Intent(activity, AccountLoginActivity.class)
            .putExtra(AccountLoginActivity.EXTRA_COMMENT_ACCOUNT, true);
        if (id != null) intent.putExtra(AccountLoginActivity.EXTRA_ACCOUNT_ID, id);
        AccountRepository repository = AccountRuntime.repository();
        if (id == null && repository != null && repository.snapshot().accounts.stream()
            .anyMatch(account -> account.type == AccountVault.Type.API_KEY)) {
            intent.putExtra(AccountLoginActivity.EXTRA_COMMENT_API_KEY_HINT, true);
        }
        focusAfterLogin = focus;
        activity.startActivityForResult(intent, LOGIN_REQUEST);
    }

    private void begin() {
        if (forceSelection) {
            showStatus(R.string.comment_choose_after_sign_in);
            chooseAccount(true);
            return;
        }
        if (selected != null && uncertain.getBoolean(selected, false)) {
            new MaterialAlertDialogBuilder(activity).setMessage(R.string.comment_unknown_confirm)
                .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.comment_send_again, (dialog, which) -> {
                    uncertain.remove(selected);
                    begin();
                }).show();
            return;
        }
        AccountVault.Account account = selectedAccount();
        AccountRepository repository = AccountRuntime.repository();
        if (!usable(account) || repository == null || busy) { render(); return; }
        String text = input.getText().toString();
        int length = text.codePointCount(0, text.length());
        if (text.trim().isEmpty() || length < MIN_COMMENT_LENGTH || length > MAX_COMMENT_LENGTH) {
            showStatus(R.string.comment_length_error, MIN_COMMENT_LENGTH, MAX_COMMENT_LENGTH);
            return;
        }
        String accountId = account.id;
        long revision = repository.accountRevision(accountId);
        long currentAttempt = ++attempt;
        cancelled = new AtomicBoolean();
        AtomicBoolean cancelFlag = cancelled;
        verificationRequest = new NhentaiLoginApi.CancelHandle();
        NhentaiLoginApi.CancelHandle handle = verificationRequest;
        busy = true;
        deleting = false;
        operationAccount = accountId;
        operationRevision = revision;
        dispatched = false;
        showStatus(R.string.comment_preparing);
        render();
        worker.execute(() -> {
            try {
                NhentaiLoginApi.Challenge challenge = NhentaiLoginApi.commentChallenge(activity.getApplicationContext(), handle);
                String nonce = challenge.difficulty == 0 ? "" : PowSolver.solve(challenge.value, challenge.difficulty, 60000, cancelFlag::get);
                String key = NhentaiLoginApi.captchaSiteKey(activity.getApplicationContext(), handle);
                post(currentAttempt, () -> verification = TurnstileDialog.show(activity, key, R.string.comment_verify_title, new TurnstileDialog.Callback() {
                    @Override public void onToken(@NonNull String token, @NonNull String userAgent, @NonNull String cookies) {
                        postComment(currentAttempt, accountId, revision, text, challenge.value, nonce, token, userAgent, cookies);
                    }
                    @Override public void onCancelled() { finishAttempt(currentAttempt, 0); }
                    @Override public void onFailure() { finishAttempt(currentAttempt, R.string.comment_verification_failed); }
                }));
            } catch (IOException | RuntimeException exception) {
                post(currentAttempt, () -> {
                    if (exception instanceof ApiRateLimitException)
                        finishRateLimitedAttempt(currentAttempt,
                            ((ApiRateLimitException) exception).getRetryAfterMillis());
                    else finishAttempt(currentAttempt, R.string.comment_verification_failed);
                });
            }
        });
    }

    private void postComment(long currentAttempt, String accountId, long revision, String text,
                             String challenge, String nonce, String token, String agent, String cookies) {
        if (!isCurrent(currentAttempt, accountId, revision)) { finishAttempt(currentAttempt, R.string.comment_session_expired); return; }
        showStatus(R.string.comment_posting);
        dispatched = true;
        mutation = new CommentMutationClient(activity, accountId, revision,
            () -> isCurrent(currentAttempt, accountId, revision));
        CommentMutationClient client = mutation;
        worker.execute(() -> {
            try {
                CommentMutationClient.Result result = client.publish(galleryId, text, token, challenge, nonce, agent, cookies);
                post(currentAttempt, () -> {
                    if (result.confirmed) {
                        if (text.equals(drafts.getString(accountId))) {
                            drafts.remove(accountId);
                            if (accountId.equals(selected)) showDraft();
                        }
                        finishAttempt(currentAttempt, R.string.comment_posted);
                        published.accept(result.comment);
                    } else {
                        if (result.status == 401) requireSignIn(accountId);
                        if (result.status == 429) finishRateLimitedAttempt(currentAttempt, result.retryAfterMillis);
                        else finishAttempt(currentAttempt, result.accountTooNew
                            ? R.string.comment_account_too_new : errorForStatus(result.status));
                    }
                });
            } catch (IOException | RuntimeException exception) {
                post(currentAttempt, () -> finishMutationFailure(currentAttempt, accountId, exception));
            }
        });
    }

    private boolean isCurrent(long currentAttempt, String accountId, long revision) {
        AccountRepository repository = AccountRuntime.repository();
        return !destroyed && !cancelled.get() && attempt == currentAttempt && accountId.equals(selected)
            && repository != null && repository.accountRevision(accountId) == revision;
    }

    private int errorForStatus(int code) {
        if (code == 401) return R.string.comment_session_expired;
        if (code == 429) return R.string.comment_rate_limited;
        if (code == 503) return R.string.comment_disabled;
        if (deleting) return code >= 500 ? R.string.comment_delete_unknown : R.string.comment_delete_failed;
        if (code == 403) return R.string.comment_verification_failed;
        if (code >= 500) return R.string.comment_unknown;
        return R.string.comment_rejected;
    }

    private int unknownStatus() {
        return deleting ? R.string.comment_delete_unknown : R.string.comment_unknown;
    }

    private void requireSignIn(String accountId) {
        reauthenticate = accountId;
        reauthenticateRevision = operationRevision;
    }

    private void finishMutationFailure(long currentAttempt, String accountId, Exception exception) {
        if (exception instanceof ApiRateLimitException) {
            finishRateLimitedAttempt(currentAttempt, ((ApiRateLimitException) exception).getRetryAfterMillis());
            return;
        }
        int message = unknownStatus();
        if (exception instanceof AccountSessionException) {
            AccountSessionException.Reason reason = ((AccountSessionException) exception).getReason();
            if (reason == AccountSessionException.Reason.EXPIRED) {
                requireSignIn(accountId);
                message = R.string.comment_session_expired;
            } else if (reason == AccountSessionException.Reason.TEMPORARY) {
                message = R.string.unable_to_connect_to_the_site;
            }
        }
        finishAttempt(currentAttempt, message);
    }

    private void post(long currentAttempt, Runnable task) {
        activity.runOnUiThread(() -> { if (!destroyed && currentAttempt == attempt) task.run(); });
    }

    private void finishAttempt(long currentAttempt, int message) {
        if (destroyed || currentAttempt != attempt) return;
        busy = false;
        dispatched = false;
        verification = null;
        mutation = null;
        if (selected != null && message == R.string.comment_unknown) uncertain.putBoolean(selected, true);
        if (message == 0) FeedbackCenter.cancel(activity, FEEDBACK_KEY); else showStatus(message);
        render();
    }

    private void finishRateLimitedAttempt(long currentAttempt, long retryAfterMillis) {
        if (destroyed || currentAttempt != attempt) return;
        busy = false;
        dispatched = false;
        verification = null;
        mutation = null;
        if (retryAfterMillis > 0 && retryAfterMillis <= 7L * 24 * 60 * 60 * 1000) {
            String time = LocalizedDateTime.formatDeadline(activity,
                System.currentTimeMillis() + retryAfterMillis);
            FeedbackCenter.show(activity, new FeedbackMessage(activity.getString(R.string.api_rate_limited_until, time),
                FeedbackMessage.Category.WARNING, FeedbackMessage.Priority.NORMAL, FEEDBACK_KEY, 8000, false, null, null));
        } else {
            showStatus(R.string.api_rate_limited);
        }
        render();
    }

    private void showStatus(int message, Object... arguments) {
        boolean progress = message == R.string.comment_preparing || message == R.string.comment_posting
            || message == R.string.comment_deleting;
        boolean success = message == R.string.comment_posted || message == R.string.comment_deleted;
        boolean unknown = message == R.string.comment_unknown || message == R.string.comment_delete_unknown;
        String account = selected;
        String actionLabel = null;
        FeedbackMessage.Action action = null;
        if (unknown) {
            actionLabel = activity.getString(R.string.comment_refresh);
            action = host -> ((GalleryActivity) host).refreshComments();
        } else if (message == R.string.comment_session_expired && account != null) {
            actionLabel = activity.getString(R.string.comment_login_action);
            action = host -> ((GalleryActivity) host).reauthenticateCommentAccount(account);
        }
        FeedbackMessage.Category category = progress ? FeedbackMessage.Category.NEUTRAL
            : success ? FeedbackMessage.Category.SUCCESS : FeedbackMessage.Category.WARNING;
        long duration = progress ? 120000 : success ? 3000 : 8000;
        String text = arguments.length == 0 ? activity.getString(message) : activity.getString(message, arguments);
        FeedbackCenter.show(activity, new FeedbackMessage(text, category,
            FeedbackMessage.Priority.NORMAL, FEEDBACK_KEY, duration, false, actionLabel, action));
    }
}
