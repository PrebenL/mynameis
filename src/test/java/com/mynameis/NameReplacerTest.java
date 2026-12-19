package com.mynameis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class NameReplacerTest
{
	@Test
	public void replacesNameInText()
	{
		NameReplacer r = new NameReplacer("Bob", "Zezima", AccountIcon.ORIGINAL);
		assertEquals("Zezima has reached level 99.", r.replaceNames("Bob has reached level 99."));
		assertEquals("<col=ff0000>Zezima</col>", r.replaceNames("<col=ff0000>Bob</col>"));
	}

	@Test
	public void doesNotReplaceInsideOtherWords()
	{
		NameReplacer r = new NameReplacer("Bob", "Zezima", AccountIcon.ORIGINAL);
		assertEquals("Bobby and Bob2", r.replaceNames("Bobby and Bob2"));
	}

	@Test
	public void matchesSpaceVariants()
	{
		NameReplacer r = new NameReplacer("Iron Bob", "Zezima", AccountIcon.ORIGINAL);
		assertEquals("Zezima", r.replaceNames("Iron\u00A0Bob"));
		assertEquals("Zezima", r.replaceNames("iron_bob"));
	}

	@Test
	public void isIdempotentWhenDisplayNameContainsRealName()
	{
		NameReplacer r = new NameReplacer("Bob", "Big Bob", AccountIcon.ORIGINAL);
		String once = r.replaceNames("Bob says hi");
		assertEquals("Big Bob says hi", once);
		assertEquals(once, r.replaceNames(once));
	}

	@Test
	public void swapsIronmanIcon()
	{
		NameReplacer r = new NameReplacer("Bob", "Zezima", AccountIcon.HARDCORE_IRONMAN);
		assertEquals("<img=10>Zezima", r.formatOwnName("<img=2>Bob"));
		assertEquals("<img=10>Zezima", r.formatOwnName("Bob"));
		// Non-ironman icons, like a moderator crown, are kept
		assertEquals("<img=0><img=10>Zezima", r.formatOwnName("<img=0><img=3>Bob"));
		// Running again changes nothing
		assertEquals("<img=10>Zezima", r.formatOwnName("<img=10>Zezima"));
	}

	@Test
	public void removesIconWithNone()
	{
		NameReplacer r = new NameReplacer("Bob", "", AccountIcon.NONE);
		assertTrue(r.isActive());
		assertFalse(r.isRenaming());
		assertEquals("Bob", r.formatOwnName("<img=2>Bob"));
	}

	@Test
	public void keepsIconWithOriginal()
	{
		NameReplacer r = new NameReplacer("Bob", "Zezima", AccountIcon.ORIGINAL);
		assertEquals("<img=2>Zezima: hello", r.formatOwnName("<img=2>Bob: hello"));
	}

	@Test
	public void inactiveWithoutChanges()
	{
		assertFalse(new NameReplacer("Bob", "", AccountIcon.ORIGINAL).isActive());
	}

	@Test
	public void recognisesOwnName()
	{
		NameReplacer r = new NameReplacer("Iron Bob", "Zezima", AccountIcon.ORIGINAL);
		assertTrue(r.isOwnName("<img=2>Iron\u00A0Bob"));
		assertFalse(r.isOwnName("Iron Bobby"));
	}

	@Test
	public void revertsNames()
	{
		NameReplacer r = new NameReplacer("Bob", "Zezima", AccountIcon.ORIGINAL);
		assertEquals("Bob has reached level 99.", r.revertNames("Zezima has reached level 99."));
	}
}
