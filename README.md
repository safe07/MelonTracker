# Melon Farm Stats (Fabric, Minecraft 1.21.8)

Client-side HUD for your melon farm. Works alongside Melon Planter.

## Keys
- **J**: open settings (set farm corners, goals, HUD options)
- **H**: show/hide the HUD
(Rebind under Options > Controls > Key Binds > Melon Farm Stats.)

## Setting up your farm area
1. Stand on the floor of your **bottom** layer, in one corner of the farm. Press J, then click **Set Corner 1**.
2. Stand on the floor of your **top** layer, in the opposite corner. Press J, then click **Set Corner 2**.
The area is saved per server, so you only do this once.

## What the HUD shows
- Ready melons in the farm (total and per layer) and what they're worth
- Missing stems (compared to the most stems the mod has seen in your farm)
- Session: melons and slices per minute/hour and earnings per hour.
  Resets after 5 minutes away from the farm.
- Today: earnings and melons. Resets at 1:00 AM.
- Melons until next Silver and next Gold, with time estimate
- Slices you're carrying and their value
- Tool name, Efficiency, Fortune, durability (warns when low)
- Flashing warning when your inventory is full

Earnings are estimates from slices collected, at 64 slices = 3 Bronze
(change "Bronze per 64 slices" in settings if the NPC price changes).

## Goals
In settings, enter a money amount (Gold/Silver/Bronze) and click **Start money goal**,
or enter minutes and click **Start time goal** (counts time spent at the farm).
A boss-style bar appears at the top of the screen. Change "Goal bar" to move it
lower if it overlaps a server boss bar.

Stats are saved in `.minecraft/config/melonfarm.json`.
