package com.neuedu.reggie.dto.cart;

/** 将商品不可售、口味失效等情况编码为页面可处理的状态。 */
public enum CartItemIssue {
    UNAVAILABLE,
    FLAVOR_CHANGED
}
