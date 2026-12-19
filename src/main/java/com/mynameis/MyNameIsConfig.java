package com.mynameis;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup(MyNameIsConfig.GROUP)
public interface MyNameIsConfig extends Config
{
	String GROUP = "mynameis";
	String REFRESH_KEY = "refresh";

	@ConfigItem(
		keyName = "displayName",
		name = "Display name",
		description = "The name shown instead of your own in the chatbox and interfaces. Leave empty to keep your real name.",
		position = 0
	)
	default String displayName()
	{
		return "";
	}

	@ConfigItem(
		keyName = "accountIcon",
		name = "Account icon",
		description = "The account-type icon shown in front of your name in the chatbox",
		position = 1
	)
	default AccountIcon accountIcon()
	{
		return AccountIcon.ORIGINAL;
	}

	/**
	 * Works as a button: every click, ticking or unticking, triggers a refresh.
	 * The config panel does not redraw when a plugin changes a value, so the box cannot untick itself.
	 */
	@ConfigItem(
		keyName = REFRESH_KEY,
		name = "Refresh",
		description = "Click to put your real name and icon back and reapply the settings everywhere. Every click refreshes; whether the box is ticked does not matter.",
		position = 2
	)
	default boolean refresh()
	{
		return false;
	}
}
