package com.lifeflow.account;

import com.lifeflow.model.User;

/**
 * 免密登录选择列表使用的账号摘要。
 */
public record AccountSummary(String profileName, User user) {
}
