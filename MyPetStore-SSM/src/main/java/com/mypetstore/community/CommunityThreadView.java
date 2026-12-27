package com.mypetstore.community;

import java.util.List;

public record CommunityThreadView(long id, String author, String content, String createdAt,
                                  List<CommunityReplyView> replies) {
}
