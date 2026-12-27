package com.mypetstore.community;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.ModelAndView;

@Slf4j
@ControllerAdvice(assignableTypes = CommunityController.class)
public class CommunityErrorHandler {
    @ExceptionHandler(CommunityRequestException.class)
    ModelAndView rejected(CommunityRequestException failure) {
        HttpStatus status = failure.reason() == CommunityRequestException.Reason.COMMENT_UNAVAILABLE
                ? HttpStatus.NOT_FOUND
                : HttpStatus.BAD_REQUEST;
        return error(status, "评论未发表", failure.getMessage());
    }

    @ExceptionHandler(Exception.class)
    ModelAndView unavailable(Exception failure) {
        log.warn("社区暂时无法处理请求，类型：{}", failure.getClass().getSimpleName());
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "社区暂时无法访问", "请稍后返回社区重试。");
    }

    private static ModelAndView error(HttpStatus status, String title, String message) {
        var response = new ModelAndView("community/request-error");
        response.setStatus(status);
        response.addObject("title", title);
        response.addObject("message", message);
        return response;
    }
}
