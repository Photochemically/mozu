// Separate, disposable server_scripts fixture. Never included in the pack.
// Requires a development-world signature, a player tag and a single registered first-open source.
PlayerEvents.inventoryOpened(function(event) {
  const player = event.getEntity()
  if (!player.getTags().contains('mozu_b4_delivery')) return
  const menu = event.getInventoryContainer()
  const api = Java.loadClass('dev.expedition.bridge.content.wda.OpeningRewards')
  const direct = api.offer(player, menu, 'probe:paper', 'minecraft:paper', 'PLAYER', 1, 0)
  if (!direct) return
  const duplicate = api.offer(player, menu, 'probe:paper', 'minecraft:paper', 'PLAYER', 1, 0)
  const box = api.offer(player, menu, 'probe:torch', 'minecraft:torch', 'BOX', 3, 20)
  const later = api.offer(player, menu, 'probe:bread', 'minecraft:bread', 'PLAYER', 1, 40)
  console.info('[B4 delivery] direct=' + direct + ' duplicate=' + duplicate + ' box=' + box + ' later=' + later)
})
