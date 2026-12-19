package com.mynameis;

import com.google.inject.Provides;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.UnaryOperator;
import javax.inject.Inject;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.MessageNode;
import net.runelite.api.Player;
import net.runelite.api.ScriptID;
import net.runelite.api.events.BeforeRender;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ScriptPostFired;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.util.Text;

@Slf4j
@PluginDescriptor(
	name = "My Name Is",
	description = "Changes how your name and account-type icon appear in the chatbox and interfaces (visible only to you)",
	tags = {"name", "username", "display", "ironman", "icon", "streamer", "cosmetic"}
)
public class MyNameIsPlugin extends Plugin
{
	/**
	 * Channel chat types whose rank icon the game finds by looking up the sender's name
	 */
	private static final Set<ChatMessageType> NAME_LOOKUP_TYPES = EnumSet.of(
		ChatMessageType.CLAN_CHAT,
		ChatMessageType.CLAN_GUEST_CHAT,
		ChatMessageType.CLAN_GIM_CHAT,
		ChatMessageType.FRIENDSCHAT
	);

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private MyNameIsConfig config;

	/**
	 * The player's real name, or null until the local player has loaded
	 */
	private String realName;

	/**
	 * Null while there is nothing to change
	 */
	private NameReplacer replacer;

	/**
	 * Chat messages this plugin rewrote, with their original text so they can be restored
	 */
	private final Map<MessageNode, ChangedMessage> changedMessages = new WeakHashMap<>();

	/**
	 * Widgets known to show the name. The game may rewrite their text at any time, so these
	 * are re-checked every frame; a full widget scan only happens once per game tick.
	 */
	private final Set<Widget> nameWidgets = Collections.newSetFromMap(new WeakHashMap<>());

	@RequiredArgsConstructor
	private static class ChangedMessage
	{
		private final String originalName;
		private final String originalValue;
		private final String newName;
		private final String newValue;
	}

	@Provides
	MyNameIsConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(MyNameIsConfig.class);
	}

	@Override
	protected void startUp()
	{
		clientThread.invoke(this::reload);
	}

	@Override
	protected void shutDown()
	{
		clientThread.invoke(() ->
		{
			revertAll();
			realName = null;
		});
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (MyNameIsConfig.GROUP.equals(event.getGroup()))
		{
			clientThread.invoke(this::reload);
		}
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		if (event.getGameState() == GameState.LOGIN_SCREEN)
		{
			// The next login may be a different account
			revertAll();
			realName = null;
		}
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		if (realName == null)
		{
			// The local player is not available yet when the game state changes to LOGGED_IN
			if (getLocalName() != null)
			{
				reload();
			}
			return;
		}

		scanWidgets();
	}

	// Run after other plugins, so ones that check whether a message is from you still see your real name
	@Subscribe(priority = -10)
	public void onChatMessage(ChatMessage event)
	{
		if (replacer != null)
		{
			applyToMessage(event.getMessageNode());
		}
	}

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded event)
	{
		if (replacer != null && replacer.isRenaming())
		{
			// The interface's text is filled in by its load scripts, which run after this event
			clientThread.invokeLater(this::scanWidgets);
		}
	}

	@Subscribe
	public void onScriptPostFired(ScriptPostFired event)
	{
		int id = event.getScriptId();
		if (id == ScriptID.CHAT_PROMPT_INIT || id == ScriptID.CHAT_TEXT_INPUT_REBUILD)
		{
			updateChatInput();
		}
		else if (id == ScriptID.BUILD_CHATBOX)
		{
			scanChatbox();
		}
	}

	@Subscribe
	public void onBeforeRender(BeforeRender event)
	{
		if (replacer == null || !replacer.isRenaming() || nameWidgets.isEmpty())
		{
			return;
		}

		for (Widget widget : nameWidgets)
		{
			replaceWidgetText(widget, replacer::replaceNames);
		}
	}

	/**
	 * Re-reads the config and reapplies everything. Runs on the client thread.
	 */
	private void reload()
	{
		revertAll();

		if (realName == null)
		{
			realName = getLocalName();
			if (realName == null)
			{
				return;
			}
		}

		String fakeName = Text.removeTags(config.displayName()).replaceAll("[<>]", "").trim();
		NameReplacer newReplacer = new NameReplacer(realName, fakeName, config.accountIcon());
		if (!newReplacer.isActive())
		{
			return;
		}

		replacer = newReplacer;
		log.debug("Showing {} as {} with icon {}", realName, replacer.getDisplayName(), config.accountIcon());

		for (MessageNode node : client.getMessages())
		{
			applyToMessage(node);
		}
		client.refreshChat();
		scanWidgets();
		updateChatInput();
	}

	/**
	 * Puts back the real name everywhere it was changed. Runs on the client thread.
	 */
	private void revertAll()
	{
		if (!changedMessages.isEmpty())
		{
			for (Map.Entry<MessageNode, ChangedMessage> entry : changedMessages.entrySet())
			{
				MessageNode node = entry.getKey();
				ChangedMessage changed = entry.getValue();
				// Leave a field alone if something else has changed it since
				if (Objects.equals(node.getName(), changed.newName))
				{
					node.setName(changed.originalName);
				}
				if (Objects.equals(node.getValue(), changed.newValue))
				{
					node.setValue(changed.originalValue);
				}
			}
			changedMessages.clear();
			client.refreshChat();
		}

		if (replacer != null && replacer.isRenaming())
		{
			walkWidgets(client.getWidgetRoots(), replacer::revertNames, false);
		}

		nameWidgets.clear();
		replacer = null;
	}

	private String getLocalName()
	{
		Player player = client.getLocalPlayer();
		return player == null ? null : player.getName();
	}

	private void applyToMessage(MessageNode node)
	{
		if (node == null || changedMessages.containsKey(node))
		{
			return;
		}

		String name = node.getName();
		String value = node.getValue();
		// The game looks up the rank icon of channel messages by sender name, so renaming the
		// sender would show you as a guest. Those names are replaced on the drawn chat line instead.
		boolean keepSender = NAME_LOOKUP_TYPES.contains(node.getType());
		String newName = !keepSender && name != null && !name.isEmpty() && replacer.isOwnName(name)
			? replacer.formatOwnName(name)
			: name;
		String newValue = replacer.replaceNames(value);

		if (Objects.equals(name, newName) && Objects.equals(value, newValue))
		{
			return;
		}

		node.setName(newName);
		node.setValue(newValue);
		changedMessages.put(node, new ChangedMessage(name, value, newName, newValue));
	}

	/**
	 * The chatbox input line shows "[icon]Name: typed text"
	 */
	private void updateChatInput()
	{
		if (replacer == null)
		{
			return;
		}

		Widget input = client.getWidget(InterfaceID.Chatbox.INPUT);
		if (input == null || input.isHidden())
		{
			return;
		}

		replaceWidgetText(input, text ->
		{
			String withIcon = replacer.isOwnName(chatInputName(text)) ? replacer.formatOwnName(text) : text;
			return replacer.replaceNames(withIcon);
		});
	}

	/**
	 * @return the part of the chatbox input text before the first ':', which is the player's name
	 */
	private static String chatInputName(String text)
	{
		if (text == null)
		{
			return "";
		}
		int colon = text.indexOf(':');
		return colon < 0 ? "" : text.substring(0, colon);
	}

	/**
	 * Replaces the name in every visible widget and remembers which widgets show it.
	 */
	private void scanWidgets()
	{
		if (replacer == null || !replacer.isRenaming())
		{
			return;
		}

		nameWidgets.clear();
		walkWidgets(client.getWidgetRoots(), replacer::replaceNames, true);
	}

	/**
	 * The chat lines are rebuilt whenever a message arrives; rename them straight away
	 * rather than waiting for the next full scan.
	 */
	private void scanChatbox()
	{
		if (replacer == null || !replacer.isRenaming())
		{
			return;
		}

		Widget chatLines = client.getWidget(InterfaceID.Chatbox.SCROLLAREA);
		if (chatLines != null)
		{
			walkWidgets(new Widget[]{chatLines}, replacer::replaceNames, true);
		}
	}

	private void walkWidgets(Widget[] widgets, UnaryOperator<String> transform, boolean track)
	{
		if (widgets == null)
		{
			return;
		}

		for (Widget widget : widgets)
		{
			if (widget == null || widget.isSelfHidden())
			{
				continue;
			}

			String text = replaceWidgetText(widget, transform);
			if (track && replacer.containsName(text))
			{
				nameWidgets.add(widget);
			}

			walkWidgets(widget.getStaticChildren(), transform, track);
			walkWidgets(widget.getDynamicChildren(), transform, track);
			walkWidgets(widget.getNestedChildren(), transform, track);
		}
	}

	/**
	 * @return the widget's text after the change
	 */
	private static String replaceWidgetText(Widget widget, UnaryOperator<String> transform)
	{
		String text = widget.getText();
		if (text == null || text.isEmpty())
		{
			return text;
		}

		String newText = transform.apply(text);
		if (!text.equals(newText))
		{
			widget.setText(newText);
		}
		return newText;
	}
}
