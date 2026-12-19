package com.mynameis;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.runelite.api.IconID;

@Getter
@RequiredArgsConstructor
public enum AccountIcon
{
	ORIGINAL("Keep real icon", null),
	NONE("No icon", null),
	IRONMAN("Ironman", IconID.IRONMAN),
	ULTIMATE_IRONMAN("Ultimate ironman", IconID.ULTIMATE_IRONMAN),
	HARDCORE_IRONMAN("Hardcore ironman", IconID.HARDCORE_IRONMAN),
	GROUP_IRONMAN("Group ironman", IconID.GROUP_IRONMAN),
	HARDCORE_GROUP_IRONMAN("Hardcore group ironman", IconID.HARDCORE_GROUP_IRONMAN),
	UNRANKED_GROUP_IRONMAN("Unranked group ironman", IconID.UNRANKED_GROUP_IRONMAN);

	private final String label;
	private final IconID iconId;

	/**
	 * @return the chat image tag for this icon, or an empty string if it has none
	 */
	public String getTag()
	{
		return iconId == null ? "" : iconId.toString();
	}

	@Override
	public String toString()
	{
		return label;
	}
}
