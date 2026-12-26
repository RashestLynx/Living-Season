/** What the stove makes of things that lie in it together: the dish, and what goes in. The bigger ones come first. */
export const MEALS = [
  ["lf:chocolate_cake", [[["minecraft:cocoa_beans"], 2], [["minecraft:wheat"], 2], [["minecraft:egg", "minecraft:blue_egg", "minecraft:brown_egg"], 1], [["minecraft:sugar"], 1]]],
  ["lf:carrot_cake", [[["minecraft:carrot"], 2], [["minecraft:wheat"], 1], [["minecraft:egg", "minecraft:blue_egg", "minecraft:brown_egg"], 1], [["minecraft:sugar"], 1]]],
  ["lf:pancakes", [[["minecraft:wheat"], 2], [["minecraft:egg", "minecraft:blue_egg", "minecraft:brown_egg"], 1], [["minecraft:sugar"], 1]]],
  ["lf:pizza", [[["minecraft:wheat"], 2], [["minecraft:beetroot"], 1], [["minecraft:porkchop"], 1]]],
  ["lf:apple_pie", [[["minecraft:apple"], 2], [["minecraft:wheat"], 1], [["minecraft:sugar"], 1]]],
  ["lf:berry_pie", [[["minecraft:sweet_berries"], 2], [["minecraft:wheat"], 1], [["minecraft:sugar"], 1]]],
  ["lf:brownies", [[["minecraft:cocoa_beans"], 2], [["minecraft:egg", "minecraft:blue_egg", "minecraft:brown_egg"], 1], [["minecraft:sugar"], 1]]],
  ["lf:bacon_and_eggs", [[["minecraft:egg", "minecraft:blue_egg", "minecraft:brown_egg"], 2], [["minecraft:porkchop"], 1]]],
  ["lf:steak_and_potatoes", [[["minecraft:beef"], 1], [["minecraft:potato"], 2]]],
  ["lf:chicken_dinner", [[["minecraft:chicken"], 1], [["minecraft:carrot"], 1], [["minecraft:potato"], 1]]],
  ["lf:venison_roast", [[["deermod:venison"], 1], [["minecraft:carrot"], 1], [["minecraft:sweet_berries"], 1]]],
  ["lf:fish_and_chips", [[["minecraft:cod"], 1], [["minecraft:potato"], 2]]],
  ["lf:omelet", [[["minecraft:egg", "minecraft:blue_egg", "minecraft:brown_egg"], 2], [["minecraft:brown_mushroom"], 1]]],
  ["lf:roasted_vegetables", [[["minecraft:carrot"], 1], [["minecraft:potato"], 1], [["minecraft:beetroot"], 1]]],
  ["lf:shepherds_pie", [[["minecraft:mutton"], 1], [["minecraft:potato"], 2]]],
  ["lf:meat_pie", [[["minecraft:beef"], 1], [["minecraft:potato"], 1], [["minecraft:wheat"], 1]]],
  ["lf:chicken_pot_pie", [[["minecraft:chicken"], 1], [["minecraft:carrot"], 1], [["minecraft:wheat"], 1]]],
  ["lf:salmon_rolls", [[["minecraft:salmon"], 1], [["minecraft:kelp"], 1], [["minecraft:wheat"], 1]]],
  ["lf:french_toast", [[["minecraft:bread"], 1], [["minecraft:egg", "minecraft:blue_egg", "minecraft:brown_egg"], 1], [["minecraft:sugar"], 1]]],
  ["lf:berry_muffin", [[["minecraft:sweet_berries"], 1], [["minecraft:wheat"], 1], [["minecraft:egg", "minecraft:blue_egg", "minecraft:brown_egg"], 1]]],
  ["lf:glow_berry_muffin", [[["minecraft:glow_berries"], 1], [["minecraft:wheat"], 1], [["minecraft:egg", "minecraft:blue_egg", "minecraft:brown_egg"], 1]]],
  ["lf:chocolate_donut", [[["minecraft:cocoa_beans"], 1], [["minecraft:wheat"], 1], [["minecraft:sugar"], 1]]],
  ["lf:pumpkin_bread", [[["minecraft:pumpkin"], 1], [["minecraft:wheat"], 2]]],
  ["lf:burger", [[["minecraft:beef"], 1], [["minecraft:bread"], 1]]],
  ["lf:chicken_sandwich", [[["minecraft:chicken"], 1], [["minecraft:bread"], 1]]],
  ["lf:ham_sandwich", [[["minecraft:porkchop"], 1], [["minecraft:bread"], 1]]],
];

/** The pages of the cookbook: name, picture, what goes in. */
export const HOW = "Put everything in a stove with fuel: coal, charcoal, logs, blaze rods or dried kelp blocks. Close it, and it cooks.";
export const PAGES = [
  [
    "Apple Pie",
    "textures/items/lf_apple_pie",
    "2 apples, 1 wheat, 1 sugar"
  ],
  [
    "Bacon and Eggs",
    "textures/items/lf_bacon_and_eggs",
    "2 eggs, 1 raw porkchop"
  ],
  [
    "Berry Muffin",
    "textures/items/lf_berry_muffin",
    "1 sweet berries, 1 wheat, 1 egg"
  ],
  [
    "Berry Pie",
    "textures/items/lf_berry_pie",
    "2 sweet berries, 1 wheat, 1 sugar"
  ],
  [
    "Brownies",
    "textures/items/lf_brownies",
    "2 cocoa beans, 1 egg, 1 sugar"
  ],
  [
    "Burger",
    "textures/items/lf_burger",
    "1 raw beef, 1 bread"
  ],
  [
    "Carrot Cake",
    "textures/items/lf_carrot_cake",
    "2 carrots, 1 wheat, 1 egg, 1 sugar"
  ],
  [
    "Chicken Dinner",
    "textures/items/lf_chicken_dinner",
    "1 raw chicken, 1 carrot, 1 potato"
  ],
  [
    "Chicken Pot Pie",
    "textures/items/lf_chicken_pot_pie",
    "1 raw chicken, 1 carrot, 1 wheat"
  ],
  [
    "Chicken Sandwich",
    "textures/items/lf_chicken_sandwich",
    "1 raw chicken, 1 bread"
  ],
  [
    "Chocolate Cake",
    "textures/items/lf_chocolate_cake",
    "2 cocoa beans, 2 wheat, 1 egg, 1 sugar"
  ],
  [
    "Chocolate Donut",
    "textures/items/lf_chocolate_donut",
    "1 cocoa beans, 1 wheat, 1 sugar"
  ],
  [
    "Fish and Chips",
    "textures/items/lf_fish_and_chips",
    "1 raw cod, 2 potatoes"
  ],
  [
    "French Toast",
    "textures/items/lf_french_toast",
    "1 bread, 1 egg, 1 sugar"
  ],
  [
    "Glow Berry Muffin",
    "textures/items/lf_glow_berry_muffin",
    "1 glow berries, 1 wheat, 1 egg"
  ],
  [
    "Ham Sandwich",
    "textures/items/lf_ham_sandwich",
    "1 raw porkchop, 1 bread"
  ],
  [
    "Meat Pie",
    "textures/items/lf_meat_pie",
    "1 raw beef, 1 potato, 1 wheat"
  ],
  [
    "Omelet",
    "textures/items/lf_omelet",
    "2 eggs, 1 brown mushroom"
  ],
  [
    "Pancakes",
    "textures/items/lf_pancakes",
    "2 wheat, 1 egg, 1 sugar"
  ],
  [
    "Pizza",
    "textures/items/lf_pizza",
    "2 wheat, 1 beetroot, 1 raw porkchop"
  ],
  [
    "Pumpkin Bread",
    "textures/items/lf_pumpkin_bread",
    "1 pumpkin, 2 wheat"
  ],
  [
    "Roasted Vegetables",
    "textures/items/lf_roasted_vegetables",
    "1 carrot, 1 potato, 1 beetroot"
  ],
  [
    "Salmon Rolls",
    "textures/items/lf_salmon_rolls",
    "1 raw salmon, 1 kelp, 1 wheat"
  ],
  [
    "Shepherd's Pie",
    "textures/items/lf_shepherds_pie",
    "1 raw mutton, 2 potatoes"
  ],
  [
    "Steak and Potatoes",
    "textures/items/lf_steak_and_potatoes",
    "1 raw beef, 2 potatoes"
  ],
  [
    "Venison Roast",
    "textures/items/lf_venison_roast",
    "1 raw venison, 1 carrot, 1 sweet berries"
  ]
];
