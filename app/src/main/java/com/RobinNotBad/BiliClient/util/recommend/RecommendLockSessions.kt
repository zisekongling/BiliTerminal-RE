package com.RobinNotBad.BiliClient.util.recommend

/** 新推荐页接管该账号；旧页不能在后来的解锁之后递交写盘请求。 */
internal class RecommendLockSessions {
    class Session(val owner: Long)

    private val current = mutableMapOf<Long, Session>()

    @Synchronized
    fun open(owner: Long): Session = Session(owner).also { current[owner] = it }

    @Synchronized
    fun isCurrent(session: Session): Boolean = current[session.owner] === session

    @Synchronized
    fun ifCurrent(session: Session, action: () -> Unit) {
        if (current[session.owner] === session) action()
    }
}
