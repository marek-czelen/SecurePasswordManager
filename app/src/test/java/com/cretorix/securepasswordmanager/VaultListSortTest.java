package com.cretorix.securepasswordmanager;

import com.cretorix.securepasswordmanager.crypto.VaultItem;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;

public class VaultListSortTest {
    @Test
    public void sortsNamesUsingLocaleAndIgnoresCase() {
        VaultItem z = item("Żaba");
        VaultItem a = item("ącki");
        VaultItem plain = item("Adam");
        List<VaultItem> source = Arrays.asList(z, a, plain);
        List<VaultItem> displayed = new ArrayList<>(source);

        VaultListSort.sort(displayed, Locale.forLanguageTag("pl-PL"), false);
        assertEquals(Arrays.asList(plain, a, z), displayed);
        assertEquals(Arrays.asList(z, a, plain), source);

        VaultListSort.sort(displayed, Locale.forLanguageTag("pl-PL"), true);
        assertEquals(Arrays.asList(z, a, plain), displayed);
    }

    @Test
    public void equalNamesRetainTheirRelativeOrder() {
        VaultItem upper = item("ALFA");
        VaultItem lower = item("alfa");
        List<VaultItem> items = new ArrayList<>(Arrays.asList(upper, lower));
        VaultListSort.sort(items, Locale.US, false);
        assertEquals(Arrays.asList(upper, lower), items);
        VaultListSort.sort(items, Locale.US, true);
        assertEquals(Arrays.asList(upper, lower), items);
    }

    private static VaultItem item(String title) {
        return new VaultItem(title, "", "", "", "", "", "", "", false);
    }
}
