package com.theskyc.nreader.loginapi;

import android.content.Context;
import android.util.JsonReader;
import android.util.JsonToken;

import androidx.annotation.NonNull;

import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.ApiAuthInterceptor;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class User {
    private static final class ProfileLoad {
        final String identity;
        final long generation;
        final List<CreateUser> callbacks = new ArrayList<>();

        ProfileLoad(String identity, long generation) {
            this.identity = identity;
            this.generation = generation;
        }
    }

    private static ProfileLoad activeProfileLoad;
    private final String username;
    private final int id;
    @androidx.annotation.Nullable private final String avatarUrl;

    User(JsonReader jr) throws IOException {
        int id = -1;
        String username = null;
        String avatarUrl = null;
        boolean foundId = false;
        boolean foundUsername = false;
        jr.beginObject();
        while (jr.peek() != JsonToken.END_OBJECT) {
            switch (jr.nextName()) {
                case "id":
                    if (foundId || jr.peek() != JsonToken.NUMBER) throw new IOException("Invalid user ID");
                    foundId = true;
                    String rawId = jr.nextString();
                    if (!rawId.matches("[1-9][0-9]{0,9}")) throw new IOException("Invalid user ID");
                    try {
                        id = Integer.parseInt(rawId);
                    } catch (NumberFormatException exception) {
                        throw new IOException("Invalid user ID", exception);
                    }
                    break;
                case "username":
                    if (foundUsername || jr.peek() != JsonToken.STRING) throw new IOException("Invalid username");
                    foundUsername = true;
                    username = jr.nextString();
                    break;
                case "avatar_url":
                    if (jr.peek() == JsonToken.STRING) avatarUrl = jr.nextString();
                    else jr.skipValue();
                    break;
                default:
                    jr.skipValue();
                    break;
            }
        }
        jr.endObject();
        if (id <= 0 || username == null || username.trim().isEmpty() || username.length() > 256) {
            throw new IOException("Invalid user information");
        }
        this.username = username;
        this.id = id;
        this.avatarUrl = NhentaiLoginApi.accountAvatarUrl(avatarUrl, id);
    }

    public static void createUser(@NonNull Context context, final CreateUser createUser) {
        Context appContext = context.getApplicationContext();
        long generation = AuthStore.identityGeneration();
        if (generation < 0) return;
        String identity = AuthStore.activeIdentity(appContext);
        if (identity == null || generation != AuthStore.identityGeneration()) return;
        final ProfileLoad load;
        synchronized (User.class) {
            if (activeProfileLoad != null && activeProfileLoad.generation == generation
                && activeProfileLoad.identity.equals(identity)) {
                if (createUser != null) activeProfileLoad.callbacks.add(createUser);
                return;
            }
            load = new ProfileLoad(identity, generation);
            if (createUser != null) load.callbacks.add(createUser);
            activeProfileLoad = load;
        }

        try {
            Global.getClient(appContext)
                .newCall(new Request.Builder().url(Utility.getAuthenticatedApiBaseUrl(appContext) + "user")
                    .tag(ApiAuthInterceptor.ExpectedIdentity.class, new ApiAuthInterceptor.ExpectedIdentity(identity,
                        () -> generation == AuthStore.identityGeneration())).build())
                .enqueue(new Callback() {
                    @Override
                    public void onFailure(@NonNull Call call, @NonNull IOException e) {
                        finishProfileLoad(load);
                        LogUtility.w("Unable to load account profile: " + e.getClass().getSimpleName());
                    }

                    @Override
                    public void onResponse(@NonNull Call call, @NonNull Response response) {
                        User user = null;
                        boolean updatedLogin = false;
                        try (Response received = response) {
                            if (!received.isSuccessful() || received.body() == null) return;
                            user = readResponse(received.body());
                            com.theskyc.nreader.settings.AccountRepository repository =
                                com.theskyc.nreader.settings.AccountRuntime.repository();
                            if (repository != null) {
                                synchronized (repository) {
                                    if (generation != AuthStore.identityGeneration()
                                        || !repository.updateProfile(identity, repository.identityGeneration(),
                                            user.id, user.username, user.avatarUrl)) return;
                                }
                                AuthStore.notifyAccountProfileChanged();
                            }
                            updatedLogin = Login.updateUserIfCurrent(appContext, identity, generation, user);
                        } catch (IOException | RuntimeException exception) {
                            LogUtility.w("Unable to read account profile: " + exception.getClass().getSimpleName());
                        } finally {
                            List<CreateUser> callbacks = finishProfileLoad(load);
                            if (updatedLogin && user != null) {
                                for (CreateUser callback : callbacks) {
                                    try {
                                        callback.onCreateUser(user);
                                    } catch (RuntimeException exception) {
                                        LogUtility.w("Account profile callback failed: "
                                            + exception.getClass().getSimpleName());
                                    }
                                }
                            }
                        }
                    }
                });
        } catch (RuntimeException exception) {
            finishProfileLoad(load);
            throw exception;
        }
    }

    private static List<CreateUser> finishProfileLoad(@NonNull ProfileLoad load) {
        synchronized (User.class) {
            if (activeProfileLoad != load) return Collections.emptyList();
            activeProfileLoad = null;
            return new ArrayList<>(load.callbacks);
        }
    }

    public static User readResponse(@NonNull ResponseBody body) throws IOException {
        if (body.contentLength() > 65536 || body.source().request(65537))
            throw new IOException("Account profile response too large");
        JsonReader reader = new JsonReader(body.charStream());
        User user = new User(reader);
        if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Invalid user information");
        return user;
    }

    @NonNull
    @Override
    public String toString() {
        return username + '(' + id + ')';
    }

    public String getUsername() {
        return username;
    }

    public int getId() {
        return id;
    }

    @androidx.annotation.Nullable
    public String getAvatarUrl() {
        return avatarUrl;
    }

    public interface CreateUser {
        void onCreateUser(User user);
    }


}
