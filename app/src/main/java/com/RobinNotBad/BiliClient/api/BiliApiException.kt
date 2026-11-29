package com.RobinNotBad.BiliClient.api

/**
 * 接口回了 `code != 0`、且没给 `data` 时抛出的异常，把错误码带到上层。
 *
 * 为什么需要它（反馈 #328）：`UserInfoApi.getCurrentUserInfo()` 原来在 data 缺失时一律返回
 * `mid=0` 的占位对象（`new UserInfo(0, "加载失败", …)`）并且不抛异常，界面只能靠「mid<=0」
 * 判断「没拿到账号数据」，于是**所有** code≠0 都被说成「登录可能已失效，点我重新登录」——
 * 用户明明没退出登录，却被告知退出登录了（风控 -352/-412、接口临时拒绝都会走到这里）。
 *
 * 把 code 透出去之后，界面就能区分「服务端明确要求登录（-101）」和「这一次请求被拒绝（其它 code）」：
 * 前者给登录页，后者给重试。
 *
 * 是 `RuntimeException`（未检查异常）：不影响 Java 侧既有 `throws IOException, JSONException` 签名，
 * 但**调用方必须显式处理**——只捕获 IOException / JSONException 的地方会漏掉它。
 *
 * @param code 接口返回的 `code` 字段
 * @param apiMessage 接口返回的 `message` 字段（可能为空串）
 */
class BiliApiException(val code: Int, apiMessage: String) :
    RuntimeException("接口返回 code=" + code + "（" + apiMessage + "）")
