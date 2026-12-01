package io.github.springstudent.common.filter.client;


import io.github.springstudent.common.bean.RpcMqttReq;
import io.github.springstudent.common.filter.RpcMqttChain;
import io.github.springstudent.common.filter.RpcMqttContext;
import io.github.springstudent.common.filter.RpcMqttFilter;
import io.github.springstudent.common.filter.RpcMqttResult;

/**
 * 链尾硬清理：把当前线程的上下文直接清空。
 * <p>
 * 框架链路已不再注册它——{@code ClientContextFilter} 会在自己的 finally 里恢复进入前的
 * 上下文，既有兜底效果，也不会破坏嵌套调用。本类保留给"需要确定性地清空线程上下文"
 * 的场景；注意它执行的是<strong>清空</strong>而不是恢复，放进嵌套调用的内层链路会把
 * 外层上下文一起清掉。
 *
 * @author ZhouNing
 * @date 2025/7/29 8:52
 **/
public class ClearContextFilter implements RpcMqttFilter {

    @Override
    public RpcMqttResult invoke(RpcMqttReq rpcMqttReq, RpcMqttChain chain) throws Exception {
        try {
            return chain.doFilter(rpcMqttReq);
        } finally {
            RpcMqttContext.removeContext();
        }
    }

    @Override
    public int getOrder() {
        return Integer.MAX_VALUE;
    }

}
