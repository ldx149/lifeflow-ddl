package com.lifeflow.account;

import com.lifeflow.DataLayer;
import com.lifeflow.model.User;

/**
 * 一个本地账号及其独立数据层。
 */
public record AccountSession(String profileName, User user, DataLayer dataLayer) {
}
