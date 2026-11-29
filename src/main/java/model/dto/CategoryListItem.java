package model.dto;

public class CategoryListItem {
    private final Long id;
    private final String name;

    public CategoryListItem(Long id, String name) {
        this.id = id;
        this.name = name;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }
}