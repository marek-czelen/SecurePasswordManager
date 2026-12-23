package com.cretorix.securepasswordmanager;

import com.cretorix.securepasswordmanager.crypto.VaultItem;

import java.text.Collator;
import java.util.List;
import java.util.Locale;

final class VaultListSort {
    private VaultListSort() { }

    static void sort(List<VaultItem> items, Locale locale, boolean descending) {
        Collator collator = Collator.getInstance(locale);
        collator.setStrength(Collator.SECONDARY);
        items.sort((first, second) -> descending
                ? collator.compare(second.title, first.title)
                : collator.compare(first.title, second.title));
    }
}
