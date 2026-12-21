/**
 * Copyright 2010-2018 the original author or authors.
 * <p>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package app.jpetstore.account;

import app.jpetstore.account.domain.Account;
import app.jpetstore.account.service.AccountService;
import app.jpetstore.catalog.domain.Product;
import app.jpetstore.catalog.service.CatalogService;
import app.jpetstore.common.validation.BeanValidator;
import app.jpetstore.user.UserSession;
import app.jpetstore.user.UserSessionHolder;
import com.aspectran.core.activity.Translet;
import com.aspectran.core.component.bean.annotation.Autowired;
import com.aspectran.core.component.bean.annotation.Bean;
import com.aspectran.core.component.bean.annotation.Component;
import com.aspectran.core.component.bean.annotation.Dispatch;
import com.aspectran.core.component.bean.annotation.Redirect;
import com.aspectran.core.component.bean.annotation.Request;
import com.aspectran.core.component.bean.annotation.RequestToPost;
import com.aspectran.mybatis.tx.SqlSessionTransactionTemplate;
import com.aspectran.mybatis.tx.TransactionDefinition;
import com.aspectran.utils.ExceptionUtils;
import com.aspectran.utils.StringUtils;
import com.aspectran.web.support.http.HttpStatusSetter;
import org.jspecify.annotations.NonNull;

import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;
import java.util.Map;

/**
 * The Class AccountActivity.
 *
 * @author Juho Jeong
 */
@Component
@Bean
public class AccountActivity {

    public AccountService accountService;

    public CatalogService catalogService;

    public UserSessionHolder userSessionHolder;

    private final SqlSessionTransactionTemplate txTemplate;

    @Autowired
    public AccountActivity(AccountService accountService,
                           CatalogService catalogService,
                           UserSessionHolder userSessionHolder,
                           SqlSessionTransactionTemplate txTemplate) {
        this.accountService = accountService;
        this.catalogService = catalogService;
        this.userSessionHolder = userSessionHolder;
        this.txTemplate = txTemplate;
    }

    @Request("/account/newAccountForm")
    @Dispatch("account/NewAccountForm")
    public void newAccountForm() {
    }

    /**
     * New account.
     */
    @RequestToPost("/account/newAccount")
    @Redirect("/account/signonForm?created=true")
    public void newAccount(Translet translet,
                           Account account,
                           @NonNull BeanValidator beanValidator) {
        beanValidator.validate(account, Account.Create.class);
        if (beanValidator.hasErrors()) {
            HttpStatusSetter.badRequest(translet);
            translet.setAttribute("account", account);
            translet.setAttribute("errors", beanValidator.getErrors());
            translet.forward("/account/newAccountForm");
            return;
        }

        try {
            accountService.insertAccount(account);
        } catch (Exception e) {
            if (ExceptionUtils.hasCause(e, SQLIntegrityConstraintViolationException.class)) {
                HttpStatusSetter.badRequest(translet);
                translet.setAttribute("account", account);
                translet.setAttribute("errors", Map.of(
                        "usernameDuplicated", translet.getMessage("common.validation.usernameDuplicated.message")));
                translet.forward("/account/newAccountForm");
                return;
            }
            throw e;
        }
    }

    /**
     * Edits the account form.
     */
    @Request("/account/editAccountForm")
    @Dispatch("account/EditAccountForm")
    public void editAccountForm(@NonNull Translet translet) {
        if (translet.getAttribute("account") == null) {
            translet.setAttribute("account", userSessionHolder.get().getAccount());
        } else {
            Account account = translet.getAttribute("account");
            account.setUsername(userSessionHolder.get().getAccount().getUsername());
        }
    }

    /**
     * Edits the account.
     */
    @RequestToPost("/account/editAccount")
    @Redirect("/account/editAccountForm?updated=true")
    public void editAccount(Translet translet,
                            Account account,
                            @NonNull BeanValidator beanValidator) {
        beanValidator.validate(account);
        if (beanValidator.hasErrors()) {
            HttpStatusSetter.badRequest(translet);
            translet.setAttribute("account", account);
            translet.setAttribute("errors", beanValidator.getErrors());
            translet.forward("/account/editAccountForm");
            return;
        }

        String username = userSessionHolder.get().getAccount().getUsername();
        account.setUsername(username);
        accountService.updateAccount(account);

        Account account2 = accountService.getAccount(account.getUsername());
        List<Product> products = catalogService.getProductListByCategory(account2.getFavouriteCategoryId());
        UserSession userSession = userSessionHolder.get();
        userSession.setAccount(account2);
        userSession.setProducts(products);
        userSessionHolder.save(userSession);
    }

    /**
     * Signon form.
     */
    @Request("/account/signonForm")
    @Dispatch("account/SignonForm")
    public void signonForm() {
    }

    /**
     * Signon.
     */
    @RequestToPost("/account/signon")
    @Redirect("/")
    public void signon(Translet translet,
                       String username,
                       String password,
                       String referer) {
        SignonData signonData = txTemplate.execute(TransactionDefinition.readOnly(), status -> {
            Account account = accountService.getAccount(username, password);
            if (account == null) {
                return null;
            }
            account.setPassword(null);
            List<Product> products = catalogService.getProductListByCategory(account.getFavouriteCategoryId());
            return new SignonData(account, products);
        });
        if (signonData == null) {
            translet.redirect("/account/signonForm?retry=true");
        } else {
            UserSession userSession = userSessionHolder.get(false);
            if (translet.hasSessionAdapter() && translet.getSessionAdapter().getId() != null) {
                translet.getSessionAdapter().changeSessionId();
            }
            if (userSession == null) {
                userSession = new UserSession();
            }
            userSession.setAccount(signonData.account());
            userSession.setProducts(signonData.products());
            userSession.setAuthenticated(true);
            userSessionHolder.save(userSession);
            if (StringUtils.hasLength(referer)) {
                translet.redirect(referer);
            }
        }
    }

    private record SignonData(Account account, List<Product> products) {
    }

    /**
     * Signoff.
     */
    @Request("/account/signoff")
    @Redirect("/")
    public void signoff() {
        userSessionHolder.expire();
    }

}
