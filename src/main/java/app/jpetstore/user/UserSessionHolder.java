/*
 * Copyright (c) 2008-present The Aspectran Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package app.jpetstore.user;

import com.aspectran.core.adapter.SessionAdapter;
import com.aspectran.core.component.bean.annotation.Bean;
import com.aspectran.core.component.bean.annotation.Component;
import com.aspectran.core.component.bean.aware.ActivityContextAware;
import com.aspectran.core.context.ActivityContext;
import com.aspectran.utils.Assert;
import org.jspecify.annotations.NonNull;

@Component
@Bean("userSessionHolder")
public class UserSessionHolder implements ActivityContextAware {

    public static final String USER_SESSION_KEY = "user";

    private static final int LOCK_STRIPES = 64;

    private final Object[] sessionLocks = createSessionLocks();

    private ActivityContext context;

    @NonNull
    protected ActivityContext getActivityContext() {
        Assert.state(context != null, "No ActivityContext injected");
        return context;
    }

    @Override
    public void setActivityContext(@NonNull ActivityContext context) {
        this.context = context;
    }

    public UserSession get() {
        return get(true);
    }

    public UserSession get(boolean create) {
        SessionAdapter sessionAdapter = getSessionAdapter();
        try {
            UserSession userSession = sessionAdapter.getAttribute(USER_SESSION_KEY);
            if (userSession == null && create) {
                String sessionId = sessionAdapter.getId();
                if (sessionId != null) {
                    synchronized (getSessionLock(sessionId)) {
                        userSession = sessionAdapter.getAttribute(USER_SESSION_KEY);
                        if (userSession == null) {
                            userSession = new UserSession();
                            sessionAdapter.setAttribute(USER_SESSION_KEY, userSession);
                        }
                    }
                } else {
                    userSession = new UserSession();
                    sessionAdapter.setAttribute(USER_SESSION_KEY, userSession);
                }
            }
            return userSession;
        } catch (ClassCastException e) {
            // Exception that can occur if the UserSession class changes during development.
            if (create) {
                UserSession userSession = new UserSession();
                sessionAdapter.setAttribute(USER_SESSION_KEY, userSession);
                return userSession;
            } else {
                expire();
                return null;
            }
        }
    }

    private static Object @NonNull [] createSessionLocks() {
        Object[] locks = new Object[LOCK_STRIPES];
        for (int i = 0; i < LOCK_STRIPES; i++) {
            locks[i] = new Object();
        }
        return locks;
    }

    @NonNull
    private Object getSessionLock(@NonNull String sessionId) {
        return sessionLocks[(sessionId.hashCode() & 0x7fffffff) % LOCK_STRIPES];
    }

    public void save(UserSession userSession) {
        getSessionAdapter().setAttribute(USER_SESSION_KEY, userSession);
    }

    public void expire() {
        getSessionAdapter().invalidate();
    }

    @NonNull
    private SessionAdapter getSessionAdapter() {
        return getActivityContext().getCurrentActivity().getSessionAdapter();
    }

}
