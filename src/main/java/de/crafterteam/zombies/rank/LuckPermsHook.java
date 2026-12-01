package de.crafterteam.zombies.rank;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import org.bukkit.entity.Player;

/** Wird nur geladen, wenn LuckPerms installiert ist. */
final class LuckPermsHook {

    private final LuckPerms api = LuckPermsProvider.get();

    private User user(Player p) {
        return api.getUserManager().getUser(p.getUniqueId());
    }

    String prefix(Player p) {
        User u = user(p);
        String s = u == null ? null : u.getCachedData().getMetaData().getPrefix();
        return s == null ? "" : s;
    }

    String suffix(Player p) {
        User u = user(p);
        String s = u == null ? null : u.getCachedData().getMetaData().getSuffix();
        return s == null ? "" : s;
    }

    String group(Player p) {
        User u = user(p);
        return u == null ? "default" : u.getPrimaryGroup();
    }

    String groupDisplay(Player p) {
        String g = group(p);
        Group grp = api.getGroupManager().getGroup(g);
        return grp != null && grp.getDisplayName() != null ? grp.getDisplayName() : g;
    }

    int weight(Player p) {
        Group g = api.getGroupManager().getGroup(group(p));
        return g == null ? 0 : g.getWeight().orElse(0);
    }
}
