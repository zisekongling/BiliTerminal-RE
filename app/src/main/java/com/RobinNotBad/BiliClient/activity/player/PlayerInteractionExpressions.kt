package com.RobinNotBad.BiliClient.activity.player

import com.RobinNotBad.BiliClient.model.InteractionVideoData
import com.RobinNotBad.BiliClient.util.Logu
import java.util.regex.Pattern

/** Existing expression semantics for interactive-video conditions and choice assignments. */
internal class PlayerInteractionExpressions(private val currentData: () -> InteractionVideoData?) {
    private val data: InteractionVideoData? get() = currentData()

    fun evaluateCondition(condition: String): Boolean {
        if (data == null || data!!.hiddenVars == null || condition.isEmpty()) return true

        try {
            var result = condition
            for (v in data!!.hiddenVars!!) {
                if (v.idV2 != null && v.idV2!!.isNotEmpty()) {
                    val pattern = "\\b" + Pattern.quote(v.idV2!!) + "\\b"
                    result = result.replace(pattern.toRegex(), v.value.toString())
                }
                if (v.id != null && v.id!!.isNotEmpty() && v.id != v.idV2) {
                    val pattern = "\\b" + Pattern.quote(v.id!!) + "\\b"
                    result = result.replace(pattern.toRegex(), v.value.toString())
                }
            }

            return evaluateExpression(result)
        } catch (e: Exception) {
            Logu.e("互动视频", "条件判断失败: " + e.message)
            return true
        }
    }

    private fun evaluateExpression(expr: String): Boolean {
        var stripped = expr.trim()
        try {
            stripped = expr.trim()
            if (stripped.contains(">=")) {
                val parts = stripped.split(">=")
                val left = parts[0].trim().toLong()
                val right = parts[1].trim().toLong()
                return left >= right
            } else if (stripped.contains("<=")) {
                val parts = stripped.split("<=")
                val left = parts[0].trim().toLong()
                val right = parts[1].trim().toLong()
                return left <= right
            } else if (stripped.contains(">")) {
                val parts = stripped.split(">")
                val left = parts[0].trim().toLong()
                val right = parts[1].trim().toLong()
                return left > right
            } else if (stripped.contains("<")) {
                val parts = stripped.split("<")
                val left = parts[0].trim().toLong()
                val right = parts[1].trim().toLong()
                return left < right
            } else if (stripped.contains("==")) {
                val parts = stripped.split("==")
                val left = parts[0].trim().toLong()
                val right = parts[1].trim().toLong()
                return left == right
            } else if (stripped.contains("!=")) {
                val parts = stripped.split("!=")
                val left = parts[0].trim().toLong()
                val right = parts[1].trim().toLong()
                return left != right
            }
        } catch (e: Exception) {
            Logu.e("互动视频", "表达式计算失败: " + stripped)
        }
        return true
    }

    fun executeNativeAction(nativeAction: String) {
        if (data == null || data!!.hiddenVars == null || nativeAction.isEmpty()) return

        val actions = nativeAction.split(";")
        for (action in actions) {
            val trimmed = action.trim()
            if (trimmed.isEmpty()) continue

            try {
                if (trimmed.contains("=")) {
                    val parts = trimmed.split("=")
                    if (parts.size == 2) {
                        val varId = parts[0].trim()
                        val valueExpr = parts[1].trim()

                        val value = evaluateValueExpression(valueExpr)

                        for (v in data!!.hiddenVars!!) {
                            if ((v.idV2 != null && v.idV2 == varId) ||
                                (v.id != null && v.id == varId)) {
                                v.value = value
                                break
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Logu.e("互动视频", "执行动作失败: " + trimmed)
            }
        }
    }

    private fun evaluateValueExpression(expr: String): Long {
        var stripped = expr.trim()
        try {
            stripped = expr.trim()
            if (stripped.contains("+")) {
                val parts = stripped.split("\\+".toRegex()).toTypedArray()
                var sum: Long = 0
                for (part in parts) sum += evaluateValueExpression(part.trim())
                return sum
            } else if (stripped.contains("-")) {
                val parts = stripped.split("-")
                var result = evaluateValueExpression(parts[0].trim())
                for (i in 1 until parts.size) result -= evaluateValueExpression(parts[i].trim())
                return result
            } else {
                if (data != null && data!!.hiddenVars != null) {
                    for (v in data!!.hiddenVars!!) {
                        if ((v.idV2 != null && stripped == v.idV2) ||
                            (v.id != null && stripped == v.id)) {
                            return v.value
                        }
                    }
                }
                if (stripped.contains(".")) return stripped.toDouble().toLong()
                else return stripped.toLong()
            }
        } catch (e: Exception) {
            Logu.e("互动视频", "值表达式计算失败: " + stripped + ", 错误: " + e.message)
            return 0
        }
    }
}
