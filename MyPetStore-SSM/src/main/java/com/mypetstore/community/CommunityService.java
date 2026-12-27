package com.mypetstore.community;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mypetstore.web.TextInput;

import static com.mypetstore.community.CommunityRequestException.Reason.COMMENT_UNAVAILABLE;
import static com.mypetstore.community.CommunityRequestException.Reason.INVALID_INPUT;

@Service
public class CommunityService {
    static final int MAX_CONTENT = 500;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final CommunityMapper comments;

    public CommunityService(CommunityMapper comments) {
        this.comments = comments;
    }

    public List<CommunityThreadView> loadBoard() {
        List<CommunityCommentRow> rows = comments.selectAll();
        Map<Long, CommunityCommentRow> byId = new LinkedHashMap<>();
        for (CommunityCommentRow row : rows) {
            byId.put(row.id(), row);
        }

        Map<Long, List<CommunityReplyView>> repliesByThread = new LinkedHashMap<>();
        List<CommunityCommentRow> chronological = new ArrayList<>(rows);
        chronological.sort(Comparator.comparing(CommunityCommentRow::createdAt).thenComparingLong(CommunityCommentRow::id));
        for (CommunityCommentRow row : chronological) {
            if (row.parentId() == null) {
                continue;
            }
            long threadId = row.threadId() != null ? row.threadId() : row.parentId();
            CommunityCommentRow parent = byId.get(row.parentId());
            String replyTo = parent == null ? "用户" : parent.displayName();
            repliesByThread.computeIfAbsent(threadId, key -> new ArrayList<>())
                    .add(new CommunityReplyView(row.id(), row.displayName(), replyTo, row.content(), format(row)));
        }

        List<CommunityThreadView> threads = new ArrayList<>();
        for (CommunityCommentRow row : rows) {
            if (row.parentId() != null) {
                continue;
            }
            threads.add(new CommunityThreadView(row.id(), row.displayName(), row.content(), format(row),
                    List.copyOf(repliesByThread.getOrDefault(row.id(), List.of()))));
        }
        return List.copyOf(threads);
    }

    @Transactional
    public long postComment(long userId, String content) {
        String text = requireContent(content);
        comments.insertComment(userId, null, null, text);
        long id = comments.lastInsertId();
        comments.assignThread(id);
        return id;
    }

    @Transactional
    public long reply(long userId, long parentId, String content) {
        String text = requireContent(content);
        CommunityCommentRow parent = comments.selectById(parentId);
        if (parent == null) {
            throw new CommunityRequestException(COMMENT_UNAVAILABLE, "要回复的评论不存在，请刷新后重试。");
        }
        long threadId = parent.parentId() == null
                ? parent.id()
                : (parent.threadId() != null ? parent.threadId() : parent.id());
        comments.insertComment(userId, parentId, threadId, text);
        return comments.lastInsertId();
    }

    static String requireContent(String content) {
        String text = TextInput.stripWhitespace(content);
        if (text.isEmpty()) {
            throw new CommunityRequestException(INVALID_INPUT, "评论内容不能为空。");
        }
        if (text.codePointCount(0, text.length()) > MAX_CONTENT) {
            throw new CommunityRequestException(INVALID_INPUT, "评论内容不能超过 500 字。");
        }
        if (text.codePoints().anyMatch(code -> Character.isISOControl(code) && code != '\n' && code != '\r')) {
            throw new CommunityRequestException(INVALID_INPUT, "评论内容包含无效字符。");
        }
        return text;
    }

    private static String format(CommunityCommentRow row) {
        return row.createdAt() == null ? "" : TIME.format(row.createdAt());
    }
}
