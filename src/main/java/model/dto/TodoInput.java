package model.dto;

import java.time.LocalDate;

// 등록과 수정이 공통으로 받는 값이다. 회원 ID는 세션에서 별도로 가져옴
public record TodoInput(String title, String description, Integer importance, LocalDate dueDate, Long categoryId) {
}