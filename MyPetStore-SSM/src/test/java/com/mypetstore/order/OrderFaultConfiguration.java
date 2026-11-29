package com.mypetstore.order;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration(proxyBeanMethods = false)
class OrderFaultConfiguration {
    @Bean
    AfterWriteFault afterWriteFault() {
        return new AfterWriteFault();
    }

    @Intercepts(@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}))
    static final class AfterWriteFault implements Interceptor {
        private final ThreadLocal<Rule> active = new ThreadLocal<>();
        private final ConcurrentHashMap<String, AtomicInteger> executions = new ConcurrentHashMap<>();

        void arm(Class<?> mapper, String method, int occurrence) {
            active.set(new Rule(mapper.getName() + "." + method, occurrence));
        }

        void clear() {
            active.remove();
        }

        void resetCounts() {
            executions.clear();
        }

        int count(Class<?> mapper, String method) {
            var counter = executions.get(mapper.getName() + "." + method);
            return counter == null ? 0 : counter.get();
        }

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            Object result = invocation.proceed();
            var statement = (MappedStatement) invocation.getArgs()[0];
            executions.computeIfAbsent(statement.getId(), ignored -> new AtomicInteger()).incrementAndGet();
            var rule = active.get();
            if (rule != null && rule.statementId.equals(statement.getId()) && Integer.valueOf(1).equals(result)
                    && ++rule.matches == rule.occurrence) {
                throw new InjectedWriteFailure();
            }
            return result;
        }

        private static final class Rule {
            private final String statementId;
            private final int occurrence;
            private int matches;

            private Rule(String statementId, int occurrence) {
                this.statementId = statementId;
                this.occurrence = occurrence;
            }
        }
    }

    static final class InjectedWriteFailure extends RuntimeException {
        InjectedWriteFailure() {
            super("Fixture failure after successful JDBC write");
        }
    }
}
