package com.mynameis;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.Getter;
import net.runelite.client.util.Text;

/**
 * Rewrites text so the player's real name is shown as the configured display name,
 * optionally swapping the account-type icon in front of it.
 * <p>
 * Every rewrite is idempotent: running it again on its own output changes nothing,
 * which matters because widgets are rewritten repeatedly.
 */
class NameReplacer
{
	// Ironman icon tags the game may put in front of a name: <img=2>, <img=3>, <img=10>, <img=41..43>
	private static final Pattern IRONMAN_ICON = Pattern.compile("<img=(?:2|3|10|41|42|43)>");
	// The run of icon tags directly before a name
	private static final Pattern ICON_RUN = Pattern.compile("(?:<img=\\d+>)*$");

	private final String realName;
	@Getter
	private final String displayName;
	private final AccountIcon icon;
	/**
	 * Group 1 matches the display name (already replaced), group 2 the real name. Matching both in
	 * one pass stops a display name that contains the real name, like "Big Bob" for "Bob", from
	 * being replaced again.
	 */
	private final Pattern pattern;

	NameReplacer(String realName, String fakeName, AccountIcon icon)
	{
		this.realName = realName;
		this.displayName = fakeName.isEmpty() ? realName : fakeName;
		this.icon = icon;

		String fakeRegex = fakeName.isEmpty() ? "(?!)" : Pattern.quote(fakeName);
		this.pattern = Pattern.compile(
			"(?<![A-Za-z0-9])(?:(" + fakeRegex + ")|(" + nameRegex(realName) + "))(?![A-Za-z0-9])",
			Pattern.CASE_INSENSITIVE);
	}

	/**
	 * The game writes the spaces in a name as a space, a non-breaking space, '_' or '-' in different places.
	 */
	private static String nameRegex(String name)
	{
		StringBuilder sb = new StringBuilder();
		for (char c : name.toCharArray())
		{
			if (c == ' ' || c == '\u00A0' || c == '_' || c == '-')
			{
				sb.append("[ \u00A0_-]");
			}
			else
			{
				sb.append(Pattern.quote(String.valueOf(c)));
			}
		}
		return sb.toString();
	}

	boolean isRenaming()
	{
		return !displayName.equals(realName);
	}

	boolean isActive()
	{
		return isRenaming() || icon != AccountIcon.ORIGINAL;
	}

	/**
	 * @return whether the given chat sender name (which may contain icon tags) is the player's own name
	 */
	boolean isOwnName(String name)
	{
		return Text.toJagexName(Text.removeTags(name)).equalsIgnoreCase(Text.toJagexName(realName));
	}

	boolean containsName(String text)
	{
		return text != null && pattern.matcher(text).find();
	}

	/**
	 * Replaces every occurrence of the real name with the display name.
	 */
	String replaceNames(String text)
	{
		if (text == null || text.isEmpty() || !isRenaming())
		{
			return text;
		}

		Matcher m = pattern.matcher(text);
		StringBuffer sb = null;
		while (m.find())
		{
			if (m.group(2) == null)
			{
				continue; // already the display name
			}
			if (sb == null)
			{
				sb = new StringBuffer(text.length() + 16);
			}
			m.appendReplacement(sb, Matcher.quoteReplacement(displayName));
		}
		if (sb == null)
		{
			return text;
		}
		m.appendTail(sb);
		return sb.toString();
	}

	/**
	 * Replaces the first name in the text and, if an icon is configured, swaps the ironman icon
	 * directly in front of it. Used for chat sender names and the chatbox input line.
	 */
	String formatOwnName(String text)
	{
		if (text == null || text.isEmpty())
		{
			return text;
		}

		Matcher m = pattern.matcher(text);
		if (!m.find())
		{
			return text;
		}

		String before = text.substring(0, m.start());
		Matcher iconRun = ICON_RUN.matcher(before);
		iconRun.find();
		String head = before.substring(0, iconRun.start());
		String icons = iconRun.group();
		if (icon != AccountIcon.ORIGINAL)
		{
			icons = IRONMAN_ICON.matcher(icons).replaceAll("") + icon.getTag();
		}

		String name = m.group(2) != null ? displayName : m.group();
		return head + icons + name + text.substring(m.end());
	}

	/**
	 * Undoes {@link #replaceNames}: puts the real name back where the display name is.
	 */
	String revertNames(String text)
	{
		if (text == null || text.isEmpty() || !isRenaming())
		{
			return text;
		}

		Matcher m = pattern.matcher(text);
		StringBuffer sb = null;
		while (m.find())
		{
			if (m.group(1) == null)
			{
				continue;
			}
			if (sb == null)
			{
				sb = new StringBuffer(text.length() + 16);
			}
			m.appendReplacement(sb, Matcher.quoteReplacement(realName));
		}
		if (sb == null)
		{
			return text;
		}
		m.appendTail(sb);
		return sb.toString();
	}
}
