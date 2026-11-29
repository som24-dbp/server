package model.domain;

import java.time.LocalDate;

public class User {
    private Long id;
    public Long getId() {
		return id;
	}
	public void setId(Long id) {
		this.id = id;
	}
	public String getEmail() {
		return email;
	}
	public void setEmail(String email) {
		this.email = email;
	}
	public String getNickname() {
		return nickname;
	}
	public void setNickname(String nickname) {
		this.nickname = nickname;
	}
	public String getCharacterType() {
		return characterType;
	}
	public void setCharacterType(String characterType) {
		this.characterType = characterType;
	}
	public int getCharLevel() {
		return charLevel;
	}
	public void setCharLevel(int charLevel) {
		this.charLevel = charLevel;
	}
	public int getGrowthPoint() {
		return growthPoint;
	}
	public void setGrowthPoint(int growthPoint) {
		this.growthPoint = growthPoint;
	}
	public int getStreakDays() {
		return streakDays;
	}
	public void setStreakDays(int streakDays) {
		this.streakDays = streakDays;
	}
	public LocalDate getLastSettledDate() {
		return lastSettledDate;
	}
	public void setLastSettledDate(LocalDate lastSettledDate) {
		this.lastSettledDate = lastSettledDate;
	}
	private String email;
    private String nickname;
    private String characterType;
    private int charLevel;
    private int growthPoint;
    private int streakDays;
    private LocalDate lastSettledDate;
}