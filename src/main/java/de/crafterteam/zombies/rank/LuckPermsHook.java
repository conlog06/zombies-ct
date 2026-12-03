package de.crafterteam.zombies.rank;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.types.InheritanceNode;
import net.luckperms.api.node.types.PermissionNode;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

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

    /**
     * Alle Gruppen (inkl. geerbter) und lobbysystem.rank.*-Rechte des Spielers – OHNE Kontext-Filter.
     * So zählt ein Rang auch, wenn er in LuckPerms nur mit server=lobby vergeben wurde.
     * Ergebnis: Gruppennamen (klein) und Permissions (klein) in einem Set; Gruppen mit Präfix "g:".
     */
    Set<String> nodes(Player p) {
        Set<String> out = new HashSet<>();
        User u = user(p);
        if (u == null) return out;
        Deque<String> todo = new ArrayDeque<>();
        collect(u.getNodes(), out, todo);
        out.add("g:" + u.getPrimaryGroup().toLowerCase());
        todo.add(u.getPrimaryGroup().toLowerCase());
        Set<String> seen = new HashSet<>();
        while (!todo.isEmpty() && seen.size() < 64) {
            String g = todo.poll();
            if (!seen.add(g)) continue;
            Group grp = api.getGroupManager().getGroup(g);
            if (grp != null) collect(grp.getNodes(), out, todo);
        }
        return out;
    }

    private static void collect(Collection<Node> nodes, Set<String> out, Deque<String> todo) {
        for (Node n : nodes) {
            if (!n.getValue() || n.hasExpired()) continue;
            if (n instanceof InheritanceNode in) {
                String g = in.getGroupName().toLowerCase();
                out.add("g:" + g);
                todo.add(g);
            } else if (n instanceof PermissionNode pn) {
                String perm = pn.getPermission().toLowerCase();
                if (perm.startsWith("lobbysystem.rank.") || perm.startsWith("zombies.rank.")) out.add(perm);
            }
        }
    }
}
