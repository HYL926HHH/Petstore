package com.mypetstore.community;

public record CommunityReplyView(long id, String author, String replyTo, String content, String createdAt) {
}
