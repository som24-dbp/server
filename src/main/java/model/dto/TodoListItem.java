package model.dto;

import java.sql.Date;

public class TodoListItem {
    private Long id;
    private String title;
    private String status;
    private Integer importance;

    // 마감일과 카테고리는 선택 항목이라 null을 받을 수 있음
    private Date dueDate;
    private Long categoryId;

    // TODO 테이블이 아닌 V_TODO_PRIORITY 뷰에서 읽는 값
    private Integer priorityScore;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getImportance() {
        return importance;
    }

    public void setImportance(Integer importance) {
        this.importance = importance;
    }

    public Date getDueDate() {
        return dueDate;
    }

    public void setDueDate(Date dueDate) {
        this.dueDate = dueDate;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    public Integer getPriorityScore() {
        return priorityScore;
    }

    public void setPriorityScore(Integer priorityScore) {
        this.priorityScore = priorityScore;
    }
    
    // 목록과 등록·수정 응답에 공통으로 필요한 정보들
    private String description;
    private String categoryName;
    private Long ownerId;
    private String ownerNickname;
    private String createdAt;
    private String completedAt;
    private Integer inTodayPlan;

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getCategoryName() {
        return categoryName;
    }

    public void setCategoryName(String categoryName) {
        this.categoryName = categoryName;
    }

    public Long getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(Long ownerId) {
        this.ownerId = ownerId;
    }

    public String getOwnerNickname() {
        return ownerNickname;
    }

    public void setOwnerNickname(String ownerNickname) {
        this.ownerNickname = ownerNickname;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    public String getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(String completedAt) {
        this.completedAt = completedAt;
    }

    public Integer getInTodayPlan() {
        return inTodayPlan;
    }

    public void setInTodayPlan(Integer inTodayPlan) {
        this.inTodayPlan = inTodayPlan;
    }
}