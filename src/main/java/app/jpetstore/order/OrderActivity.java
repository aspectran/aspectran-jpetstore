/**
 * Copyright 2010-2018 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package app.jpetstore.order;

import app.jpetstore.account.domain.Account;
import app.jpetstore.cart.domain.Cart;
import app.jpetstore.cart.service.CartService;
import app.jpetstore.common.validation.BeanValidator;
import app.jpetstore.order.domain.Order;
import app.jpetstore.order.service.OrderService;
import app.jpetstore.user.UserSessionHolder;
import com.aspectran.core.activity.Translet;
import com.aspectran.core.component.bean.annotation.Action;
import com.aspectran.core.component.bean.annotation.Autowired;
import com.aspectran.core.component.bean.annotation.Component;
import com.aspectran.core.component.bean.annotation.Dispatch;
import com.aspectran.core.component.bean.annotation.ParamItem;
import com.aspectran.core.component.bean.annotation.Redirect;
import com.aspectran.core.component.bean.annotation.Request;
import com.aspectran.core.component.bean.annotation.RequestToPost;
import com.aspectran.mybatis.pagination.PageQuery;
import com.aspectran.utils.StringUtils;
import com.aspectran.web.support.http.HttpStatusSetter;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * The Class OrderActivity.
 *
 * @author Juho Jeong
 */
@Component
public class OrderActivity {

    private final OrderService orderService;

    private final CartService cartService;

    private final UserSessionHolder userSessionHolder;

    @Autowired
    public OrderActivity(OrderService orderService,
                         CartService cartService,
                         UserSessionHolder userSessionHolder) {
        this.orderService = orderService;
        this.cartService = cartService;
        this.userSessionHolder = userSessionHolder;
    }

    /**
     * List orders.
     */
    @Request("/order/listOrders")
    @Dispatch("order/ListOrders")
    @Action("orderList")
    public List<Order> listOrders(Translet translet, String startDate, String endDate) {
        Account account = userSessionHolder.get().getAccount();
        PageQuery pageQuery = PageQuery.of(translet, 10)
                .withParam("username", account.getUsername());
        if (StringUtils.hasText(startDate)) {
            try {
                LocalDate start = LocalDate.parse(startDate);
                pageQuery.withParam("orderDateFrom", Timestamp.valueOf(start.atStartOfDay()));
            } catch (DateTimeParseException ignored) {
            }
        }
        if (StringUtils.hasText(endDate)) {
            try {
                LocalDate end = LocalDate.parse(endDate);
                pageQuery.withParam("orderDateTo", Timestamp.valueOf(end.atTime(LocalTime.MAX)));
            } catch (DateTimeParseException ignored) {
            }
        }
        List<Order> orders = orderService.getOrdersByUsername(pageQuery);
        if (orders.isEmpty() && pageQuery.getNumber() > 1 && pageQuery.getTotalPages() > 0) {
            pageQuery = PageQuery.of(pageQuery.getTotalPages(), pageQuery.getSize())
                    .withParams(pageQuery.getParams());
            orders = orderService.getOrdersByUsername(pageQuery);
        }
        translet.setAttribute("pageInfo", pageQuery);
        return orders;
    }

    /**
     * New order form.
     */
    @Request("/order/newOrderForm")
    @Dispatch("order/NewOrderForm")
    @Action("order")
    public Order newOrderForm() {
        Account account = userSessionHolder.get().getAccount();
        Cart cart = cartService.getCart();
        if (cart != null && cart.getNumberOfItems() > 0) {
            Order order = new Order();
            order.initialize(account, cart);
            userSessionHolder.get().setOrder(order);
            return order;
        } else {
            return null;
        }
    }

    /**
     * New order.
     */
    @RequestToPost("/order/newOrder")
    public void newOrder(Translet translet,
                         Order order,
                         boolean paymentForm,
                         boolean billingForm,
                         boolean shippingForm,
                         boolean shippingAddressRequired,
                         boolean confirmed,
                         BeanValidator beanValidator) {
        Order order2 = userSessionHolder.get().getOrder();
        if (order2 == null) {
            translet.redirect("/cart/viewCart");
            return;
        }
        order2.update(order);
        translet.setAttribute("order", order2);

        if (paymentForm) {
            beanValidator.validate(order2, Order.Payment.class);
        }
        if (billingForm) {
            beanValidator.validate(order2, Order.Billing.class);
        }
        if (shippingForm) {
            beanValidator.validate(order2, Order.Shipping.class);
        }
        if (beanValidator.hasErrors()) {
            HttpStatusSetter.badRequest(translet);
            translet.setAttribute("errors", beanValidator.getErrors());
            if (shippingForm) {
                translet.dispatch("/order/ShippingForm");
            } else {
                translet.dispatch("/order/NewOrderForm");
            }
            return;
        }

        if (shippingAddressRequired) {
            translet.dispatch("order/ShippingForm");
        } else if (!confirmed) {
            translet.dispatch("order/ConfirmOrder");
        } else {
            userSessionHolder.get().clearOrder();
            translet.redirect("/cart/viewCart");
        }
    }

    /**
     * Submit order.
     */
    @RequestToPost("/order/submitOrder")
    @Redirect(
            path = "/order/viewOrder",
            parameters = {
                    @ParamItem(name = "orderId", value = "@{order^orderId}"),
                    @ParamItem(name = "submitted", value = "true")
            }
    )
    @Action("order")
    public Order submitOrder(Translet translet) {
        Order order = userSessionHolder.get().getOrder();
        if (order == null) {
            translet.redirect("/cart/viewCart");
            return null;
        }
        orderService.insertOrder(order);

        userSessionHolder.get().clearOrder();
        cartService.getCart().clear();

        return order;
    }

    /**
     * View order.
     */
    @Request("/order/viewOrder")
    @Dispatch("order/ViewOrder")
    @Action("order")
    public Order viewOrder(Translet translet, Integer orderId) {
        if (orderId == null) {
            translet.redirect("/order/listOrders");
            return null;
        }
        Order order = orderService.getOrder(orderId);
        if (order == null) {
            translet.redirect("/order/listOrders");
            return null;
        }
        return order;
    }

    /**
     * Delete order.
     */
    @Request("/order/deleteOrder/${orderId}")
    public void deleteOrder(Translet translet,
                            Integer orderId,
                            String startDate,
                            String endDate,
                            Integer page) {
        if (orderId != null) {
            orderService.deleteOrder(orderId);
        }
        StringBuilder redirectUrl = new StringBuilder("/order/listOrders");
        String sep = "?";
        if (StringUtils.hasText(startDate)) {
            redirectUrl.append(sep).append("startDate=").append(startDate);
            sep = "&";
        }
        if (StringUtils.hasText(endDate)) {
            redirectUrl.append(sep).append("endDate=").append(endDate);
            sep = "&";
        }
        if (page != null && page > 1) {
            redirectUrl.append(sep).append("page=").append(page);
        }
        translet.redirect(redirectUrl.toString());
    }

}
