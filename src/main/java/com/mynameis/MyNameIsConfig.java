package com.mynameis;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup(MyNameIsConfig.GROUP)
public interface MyNameIsConfig extends Config
{
	String GROUP = "mynameis";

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
}
