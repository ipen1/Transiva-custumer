package com.transiva.app.customer.domain;

import org.json.JSONObject;

public interface CustomerDashboardRepository {
    final class CoreResult {
        public final DashboardState order,balance;
        public final Exception balanceError;
        public CoreResult(DashboardState order,DashboardState balance,Exception balanceError) {
            this.order=order;this.balance=balance;this.balanceError=balanceError;
        }
    }
    default boolean supportsCoreRead(){return false;}
    default CoreResult loadCore(int userId,int budgetMs)throws Exception {
        throw new UnsupportedOperationException();
    }

    DashboardState load(DashboardState.Section section, int userId,
                        JSONObject order, int budgetMs) throws Exception;
}
