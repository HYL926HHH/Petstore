package com.mypetstore.community;

import java.time.LocalDateTime;

public record CommunityCommentRow(long id, Long parentId, Long threadId, long userId,
                                  String displayName, String content, LocalDateTime createdAt) {
}
