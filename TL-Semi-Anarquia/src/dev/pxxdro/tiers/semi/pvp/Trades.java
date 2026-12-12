package dev.pxxdro.tiers.semi.pvp;

import dev.pxxdro.tiers.semi.rp.PackText;
import dev.pxxdro.tiers.semi.teleport.WarmupTeleports;
import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class Trades implements BasicCommand, Listener {
    private final PackText text;
    private final PvpLedger ledger;
    private final WarmupTeleports teleports;
    private final Map<UUID, Offer> offers = new HashMap<>();

    public Trades(PackText text, PvpLedger ledger, WarmupTeleports teleports) {
        this.text = text;
        this.ledger = ledger;
        this.teleports = teleports;
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        if (!(source.getSender() instanceof Player player)) {
            source.getSender().sendMessage(text.legacy("&cApenas jogadores podem negociar."));
            return;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("cancelar")) {
            send(player, offers.remove(player.getUniqueId()) == null ? "&7Você não tem uma oferta ativa." : "&eOferta cancelada.");
            return;
        }
        if (args.length != 2) {
            send(player, "&7Segure o item e use &f/troca <jogador> <créditos>&7. Para comprar, use &f/troca aceitar <vendedor>&7.");
            return;
        }
        if (args[0].toLowerCase(Locale.ROOT).equals("aceitar")) accept(player, Bukkit.getPlayerExact(args[1]));
        else propose(player, Bukkit.getPlayerExact(args[0]), parsePrice(args[1]));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        offers.remove(id);
        offers.values().removeIf(offer -> offer.buyer().equals(id));
    }

    public void prune(long now) {
        offers.values().removeIf(offer -> offer.expires() <= now);
    }

    private void propose(Player seller, Player buyer, long price) {
        ItemStack stack = seller.getInventory().getItemInMainHand();
        if (buyer == null || seller.equals(buyer) || price <= 0 || stack.isEmpty()) {
            send(seller, "&cSegure um item e informe um jogador online e um preço válido.");
            return;
        }
        if (!canTrade(seller, buyer)) {
            send(seller, "&cVocês precisam estar perto (até 8 blocos) e fora de combate.");
            return;
        }
        long now = Instant.now().getEpochSecond();
        Offer previous = offers.get(seller.getUniqueId());
        if (previous != null && previous.expires() > now) {
            send(seller, "&cVocê já tem uma oferta. Use /troca cancelar para abri-la novamente.");
            return;
        }
        offers.put(seller.getUniqueId(), new Offer(buyer.getUniqueId(), stack.clone(), price, now + 60));
        buyer.sendMessage(text.legacy("&8[&6Troca&8] &f" + seller.getName() + " &7ofereceu &f" + stack.getAmount() + "× ")
                .append(stack.displayName()).append(Component.text(" "))
                .append(text.legacy("&7por &6" + price + " créditos&7. Use &f/troca aceitar " + seller.getName() + "&7.")));
        send(seller, "&aOferta enviada. Mantenha o item na mão até a confirmação.");
    }

    private void accept(Player buyer, Player seller) {
        long now = Instant.now().getEpochSecond();
        Offer offer = seller == null ? null : offers.get(seller.getUniqueId());
        if (offer == null || !offer.buyer().equals(buyer.getUniqueId()) || offer.expires() <= now) {
            send(buyer, "&cVocê não tem uma oferta ativa desse vendedor.");
            return;
        }
        if (!canTrade(seller, buyer)) {
            send(buyer, "&cVocês precisam estar perto (até 8 blocos) e fora de combate.");
            return;
        }
        if (!seller.getInventory().getItemInMainHand().equals(offer.item())) {
            offers.remove(seller.getUniqueId());
            send(buyer, "&cO item mudou. Oferta cancelada.");
            return;
        }
        if (!fits(buyer.getInventory(), offer.item())) {
            send(buyer, "&cLibere espaço no inventário antes de aceitar.");
            return;
        }
        UUID payee = seller.getUniqueId();
        UUID payer = buyer.getUniqueId();
        String error = ledger.transfer(payer, payee, offer.price());
        if (error != null) {
            send(buyer, "&c" + error);
            return;
        }
        offers.remove(payee);
        seller.getInventory().setItemInMainHand(ItemStack.empty());
        buyer.getInventory().addItem(offer.item().clone()).values()
                .forEach(item -> buyer.getWorld().dropItemNaturally(buyer.getLocation(), item));
        ledger.recordTrade(payee, payer, offer.price(), now);
        ledger.save();
        send(seller, "&aItem vendido por &6" + offer.price() + " créditos&a.");
        send(buyer, "&aCompra concluída. O item está no seu inventário.");
    }

    private boolean canTrade(Player seller, Player buyer) {
        return seller.getWorld().equals(buyer.getWorld()) && seller.getLocation().distanceSquared(buyer.getLocation()) <= 64
                && playable(seller) && playable(buyer) && !teleports.locked(seller) && !teleports.locked(buyer);
    }

    private static boolean playable(Player player) {
        return player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE;
    }

    private static boolean fits(PlayerInventory inventory, ItemStack item) {
        int room = 0;
        int max = Math.min(item.getMaxStackSize(), inventory.getMaxStackSize());
        for (ItemStack stack : inventory.getStorageContents()) {
            if (stack == null || stack.isEmpty()) room += max;
            else if (stack.isSimilar(item)) room += Math.max(0, max - stack.getAmount());
            if (room >= item.getAmount()) return true;
        }
        return false;
    }

    private long parsePrice(String input) {
        try {
            long amount = Long.parseLong(input);
            return amount > 0 && amount <= PvpLedger.MAX_CREDITS ? amount : 0;
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private void send(Player player, String message) {
        player.sendMessage(text.legacy(message));
    }

    private record Offer(UUID buyer, ItemStack item, long price, long expires) {}
}
