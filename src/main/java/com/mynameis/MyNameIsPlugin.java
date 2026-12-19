package com.mynameis;

import com.google.inject.Provides;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.UnaryOperator;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.MessageNode;
import net.runelite.api.Player;
import net.runelite.api.ScriptID;
import net.runelite.api.events.BeforeRender;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ScriptCallbackEvent;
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

/**
 * Changes only what is drawn: chat messages themselves are never modified, because the game's
 * chatbox script and other plugins recognise your own messages by their sender name.
 */
@Slf4j
@PluginDescriptor(
	name = "My Name Is",
	description = "Changes how your name and account-type icon appear in the chatbox and interfaces (visible only to you)",
	tags = {"name", "username", "display", "ironman", "icon", "streamer", "cosmetic"}
)
public class MyNameIsPlugin extends Plugin
{
	/**
	 * Channel chat types, where the icon in front of a name is the member's rank
	 */
	private static final Set<ChatMessageType> RANK_ICON_TYPES = EnumSet.of(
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
	 * Widgets outside the chatbox known to show the name. The game may rewrite their text at any
	 * time, so these are re-checked every frame; a full widget scan only happens once per game tick.
	 */
	private final Set<Widget> nameWidgets = Collections.newSetFromMap(new WeakHashMap<>());

	/**
	 * The chatbox input line as the game drew it and as this plugin changed it, so the
	 * change can be undone. The game only redraws the line when you type.
	 */
	private Widget chatInput;
	private String chatInputOriginalText;
	private String chatInputNewText;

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
		if (!MyNameIsConfig.GROUP.equals(event.getGroup()))
		{
			return;
		}

		if (MyNameIsConfig.REFRESH_KEY.equals(event.getKey()))
		{
			clientThread.invoke(() ->
			{
				// Also look up the name again, in case it was read before the player fully loaded
				revertAll();
				realName = null;
				reload();
			});
			return;
		}

		clientThread.invoke(this::reload);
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
	}

	@Subscribe
	public void onBeforeRender(BeforeRender event)
	{
		if (replacer == null)
		{
			return;
		}

		// One widget, and a no-op while it still shows our change
		updateChatInput();

		if (!replacer.isRenaming() || nameWidgets.isEmpty())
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

		// Redraw the chat lines already there, through onScriptCallbackEvent
		client.refreshChat();
		scanWidgets();
		updateChatInput();
	}

	/**
	 * Puts back the real name everywhere it was changed. Runs on the client thread.
	 */
	private void revertAll()
	{
		if (replacer == null)
		{
			return;
		}

		// Before the widget walk below, which would otherwise change the name in it first
		revertChatInput();

		if (replacer.isRenaming())
		{
			walkWidgets(client.getWidgetRoots(), replacer::revertNames, false);
		}

		nameWidgets.clear();
		replacer = null;

		// The messages were never changed, so redrawing the chatbox shows them as they really are
		if (client.getGameState() == GameState.LOGGED_IN)
		{
			client.refreshChat();
		}
	}

	private String getLocalName()
	{
		Player player = client.getLocalPlayer();
		return player == null ? null : player.getName();
	}

	/**
	 * The chatbox script calls this once for every chat line it draws, with the sender name and
	 * message it is about to lay out on the script stack. Changing them there changes only what is
	 * drawn, and the game positions the message after the new name itself. Runs after RuneLite's
	 * own handler (priority 0), which wraps the name in a colour tag.
	 */
	@Subscribe(priority = -1)
	public void onScriptCallbackEvent(ScriptCallbackEvent event)
	{
		if (replacer == null || !"chatMessageBuilding".equals(event.getEventName()))
		{
			return;
		}

		int[] intStack = client.getIntStack();
		Object[] objectStack = client.getObjectStack();
		int intSize = client.getIntStackSize();
		int objectSize = client.getObjectStackSize();

		MessageNode node = client.getMessages().get(intStack[intSize - 1]);
		String name = (String) objectStack[objectSize - 3];
		String message = (String) objectStack[objectSize - 2];

		if (name != null && !name.isEmpty())
		{
			// The game shows a channel member's rank icon in front of their name; keep that one
			boolean swapIcon = node == null || !RANK_ICON_TYPES.contains(node.getType());
			String newName = swapIcon && replacer.isOwnName(name) ? replacer.formatOwnName(name) : name;
			objectStack[objectSize - 3] = replacer.replaceNames(newName);
		}

		objectStack[objectSize - 2] = replacer.replaceNames(message);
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

		String text = input.getText();
		if (text == null || text.isEmpty() || text.equals(chatInputNewText))
		{
			// Nothing there, or still showing our change
			return;
		}

		String withIcon = replacer.isOwnName(chatInputName(text)) ? replacer.formatOwnName(text) : text;
		String newText = replacer.replaceNames(withIcon);
		if (text.equals(newText))
		{
			return;
		}

		input.setText(newText);
		chatInput = input;
		chatInputOriginalText = text;
		chatInputNewText = newText;
	}

	/**
	 * Puts back the chatbox input line exactly as the game last drew it, icon included,
	 * unless the game has redrawn it since.
	 */
	private void revertChatInput()
	{
		if (chatInput != null && chatInputNewText.equals(chatInput.getText()))
		{
			chatInput.setText(chatInputOriginalText);
		}
		chatInput = null;
		chatInputOriginalText = null;
		chatInputNewText = null;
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
	 * Replaces the name in every visible widget outside the chat lines and remembers which widgets show it.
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

	private void walkWidgets(Widget[] widgets, UnaryOperator<String> transform, boolean track)
	{
		if (widgets == null)
		{
			return;
		}

		for (Widget widget : widgets)
		{
			// The chat lines are changed as they are drawn, in onScriptCallbackEvent
			if (widget == null || widget.isSelfHidden() || widget.getId() == InterfaceID.Chatbox.SCROLLAREA)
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
