package ru.mevir.nyashac.command;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.mevir.nyashac.NyashAC;
import ru.mevir.nyashac.cloud.CloudManager;
import ru.mevir.nyashac.data.CheckType;
import ru.mevir.nyashac.data.DatasetSynthesizer;
import ru.mevir.nyashac.data.RecordingSession;
import ru.mevir.nyashac.data.DataManager.DatasetSummary;
import ru.mevir.nyashac.data.DatasetSynthesizer.Stats;
import ru.mevir.nyashac.ml.BaseNeuralModel;
import ru.mevir.nyashac.security.LicenseGuard;
import ru.mevir.nyashac.util.ConfigUpdater;

public class NacCommand implements CommandExecutor, TabCompleter {
   private final NyashAC plugin;
   private static final String PREFIX = "§8[§1D§9eap§bAC§8] ";

   public NacCommand(NyashAC plugin) {
      this.plugin = plugin;
   }

   public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
      if (!sender.hasPermission("deapac.admin")) {
         sender.sendMessage(Component.text("§cУ вас нет прав на использование команд DeapAC!"));
         return true;
      } else if (args.length != 0 && !args[0].equalsIgnoreCase("help")) {
         String sub = args[0].toLowerCase();
         switch (sub) {
            case "start":
               this.handleStart(sender, args, label);
               break;
            case "stop":
               this.handleStop(sender, args, label);
               break;
            case "learn":
            case "train":
               this.handleLearn(sender, args);
               break;
            case "stoplearn":
            case "trainstop":
               this.handleStopLearn(sender, args);
               break;
            case "model":
               this.handleModel(sender, args);
               break;
            case "addves":
            case "copydata":
               this.handleAddves(sender, args);
               break;
            case "monitor":
               this.handleMonitor(sender, args);
               break;
            case "delete":
            case "del":
               this.handleDelete(sender, args);
               break;
            case "offset":
            case "yoffset":
            case "height":
               this.handleOffset(sender, args);
               break;
            case "fake":
               this.handleFake(sender, args);
               break;
            case "clearfake":
            case "clearfakes":
               this.handleClearFakes(sender);
               break;
            case "reload":
               this.handleReload(sender);
               break;
            case "token":
            case "key":
               this.handleToken(sender, args);
               break;
            case "status":
               this.handleStatus(sender);
               break;
            case "learnstate":
            case "state":
               this.handleLearnState(sender);
               break;
            case "cloud":
               this.handleCloud(sender, args);
               break;
            case "debug":
               this.handleDebug(sender, args);
               break;
            case "testvl":
               this.handleTestVl(sender, args, label);
               break;
            case "disablepun":
               this.handleDisablePun(sender, args, label);
               break;
            case "datgen":
            case "synth":
               this.handleDataGen(sender, args, label);
               break;
            default:
               sender.sendMessage(Component.text("§cНеизвестная команда! Используйте §e/" + label + " help"));
         }

         return true;
      } else {
         this.sendHelp(sender, label);
         return true;
      }
   }

   private void handleStart(CommandSender sender, String[] args, String label) {
      if (args.length < 3) {
         sender.sendMessage(Component.text("§cИспользование: §e/" + label + " start <Игрок> <legit|cheat> <aim|attack|block> [НАЗВАНИЕ] [Mini|Pro]"));
         sender.sendMessage(Component.text("§7Пример: §e/" + label + " start Steve cheat aim privet"));
         sender.sendMessage(Component.text("§7Типы: §9aim §7(1), §9attack §7(2), §9block §7(3)"));
      } else {
         String targetName = args[1];
         String modeStr = args[2];
         boolean isCheat;
         if (modeStr.equalsIgnoreCase("cheat")) {
            isCheat = true;
         } else {
            if (!modeStr.equalsIgnoreCase("legit")) {
               sender.sendMessage(Component.text("§cУкажите режим: §aLegit §cили §4Cheat§c!"));
               return;
            }

            isCheat = false;
         }

         String targetTier = "Mini";
         CheckType type = CheckType.AIM;
         String customName = null;
         if (args.length >= 4) {
            String a3 = args[3].toLowerCase();
            if (a3.equals("mas") || a3.equals("pro")) {
               targetTier = "Pro";
               if (args.length >= 5) {
                  type = CheckType.fromString(args[4]);
               }

               if (args.length >= 6) {
                  customName = args[5];
               }
            } else if (a3.equals("mini")) {
               targetTier = "Mini";
               if (args.length >= 5) {
                  type = CheckType.fromString(args[4]);
               }

               if (args.length >= 6) {
                  customName = args[5];
               }
            } else {
               type = CheckType.fromString(args[3]);
               if (args.length >= 5) {
                  String a4 = args[4].toLowerCase();
                  if (a4.equals("mas") || a4.equals("pro")) {
                     targetTier = "Pro";
                     if (args.length >= 6) {
                        customName = args[5];
                     }
                  } else if (a4.equals("mini")) {
                     targetTier = "Mini";
                     if (args.length >= 6) {
                        customName = args[5];
                     }
                  } else {
                     customName = args[4];
                     if (args.length >= 6) {
                        String a5 = args[5].toLowerCase();
                        if (a5.equals("mas") || a5.equals("pro")) {
                           targetTier = "Pro";
                        } else if (a5.equals("mini")) {
                           targetTier = "Mini";
                        }
                     }
                  }
               }
            }
         }

         if (targetTier.equalsIgnoreCase("Pro") && !LicenseGuard.isProAllowed()) {
            sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §cВаша подписка не позволяет собирать данные для модели Pro!"));
         } else {
            Player target = Bukkit.getPlayer(targetName);
            if (target == null) {
               sender.sendMessage(Component.text("§cИгрок §e" + targetName + " §cне найден в сети!"));
            } else if (this.plugin.getAimTracker().isRecording(target.getUniqueId())) {
               sender.sendMessage(Component.text("§eДля игрока " + target.getName() + " уже ведётся запись паттерна!"));
            } else {
               this.plugin.getAimTracker().startRecording(target.getUniqueId(), target.getName(), isCheat, type, targetTier, customName);
               String tag = isCheat ? "§cCHEAT (Читер)" : "§aLEGIT (Легитный)";
               String customTag = customName != null && !customName.isBlank() ? " §7| Имя: §e[" + customName + "]" : "";
               sender.sendMessage(
                  Component.text(
                     String.format(
                        "%s§fЗапись для §e%s §fначата! Режим: %s §7| Модель: §b[%s] §7| Тип: §9[%d: %s]%s",
                        "§8[§1D§9eap§bAC§8] ",
                        target.getName(),
                        tag,
                        targetTier,
                        type.getId(),
                        type.getDisplayName(),
                        customTag
                     )
                  )
               );
               if (type == CheckType.BLOCK) {
                  sender.sendMessage(Component.text("§7(Crystal PvP: ставьте блоки/кристаллы и взрывайте их. Проверка окнами по 2-3 сек)."));
               } else {
                  sender.sendMessage(Component.text("§7(Окна по 3-5 сек при ударах, кулдаун 0.5s). Завершить: §e/" + label + " stop " + target.getName()));
               }
            }
         }
      }
   }

   private void handleStop(CommandSender sender, String[] args, String label) {
      if (args.length < 2) {
         sender.sendMessage(Component.text("§cИспользование: §e/" + label + " stop <Игрок>"));
      } else {
         String targetName = args[1];
         Player target = Bukkit.getPlayer(targetName);
         RecordingSession session;
         if (target != null) {
            session = this.plugin.getAimTracker().stopRecording(target.getUniqueId());
         } else {
            Map<UUID, RecordingSession> active = this.plugin.getAimTracker().getActiveRecordings();
            UUID foundUuid = null;

            for (Entry<UUID, RecordingSession> entry : active.entrySet()) {
               if (entry.getValue().getPlayerName().equalsIgnoreCase(targetName)) {
                  foundUuid = entry.getKey();
                  break;
               }
            }

            session = foundUuid != null ? this.plugin.getAimTracker().stopRecording(foundUuid) : null;
         }

         if (session == null) {
            sender.sendMessage(Component.text("§cДля игрока §e" + targetName + " §cне было активной записи!"));
         } else {
            int count = session.getSampleCount();
            if (count == 0) {
               sender.sendMessage(Component.text("§eЗапись завершена, но полных окон поведения не было собрано. Файл не сохранён."));
            } else {
               try {
                  this.plugin.getDataManager().saveSession(session);
                  String mode = session.isCheat() ? "§cCHEAT" : "§aLEGIT";
                  sender.sendMessage(
                     Component.text(
                        String.format(
                           "%s§fСессия игрока §e%s §fсохранена! (%s §7| §9%s§f) Сэмплов окон: §a%d",
                           "§8[§1D§9eap§bAC§8] ",
                           session.getPlayerName(),
                           mode,
                           session.getCheckType().getDisplayName(),
                           count
                        )
                     )
                  );
                  sender.sendMessage(
                     Component.text("§7Всего файлов в базе: §e" + this.plugin.getDataManager().getFileCount() + "§7. Обучить: §9/" + label + " learn")
                  );
               } catch (IOException var11) {
                  sender.sendMessage(Component.text("§cОшибка при сохранении: " + var11.getMessage()));
               }
            }
         }
      }
   }

   private void handleLearn(CommandSender sender, String[] args) {
      String targetModel = args.length >= 2 ? args[1] : this.plugin.getModelManager().getActiveModelName();
      if (targetModel.equalsIgnoreCase("mas")) {
         targetModel = "Pro";
      }

      boolean isPro = "Pro".equalsIgnoreCase(targetModel);
      CheckType filterType = null;
      if (args.length >= 3 && !args[2].equalsIgnoreCase("all")) {
         filterType = CheckType.fromString(args[2]);
      }

      if (filterType != null && this.plugin.getModelManager().isTraining(isPro, filterType)) {
         sender.sendMessage(
            Component.text(
               "§8[§1D§9eap§bAC§8] §cОбучение модели " + (isPro ? "Pro" : "Mini") + " [" + filterType.getDisplayName() + "] уже выполняется в фоне!"
            )
         );
      } else {
         String typeName = filterType != null ? filterType.getDisplayName() : "Все";
         sender.sendMessage(
            Component.text(String.format("%s§fЗапуск обучения модели §b%s §f(Категория: §9%s§f)...", "§8[§1D§9eap§bAC§8] ", isPro ? "Pro" : "Mini", typeName))
         );
         this.plugin.getModelManager().trainAsync(targetModel, filterType, msg -> {
            sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] " + msg));
            if (!(sender instanceof ConsoleCommandSender)) {
               this.plugin.getLogger().info("[Training] " + msg);
            }
         });
      }
   }

   private void handleStopLearn(CommandSender sender, String[] args) {
      if (!this.plugin.getModelManager().isTraining()) {
         sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §eВ данный момент никакие нейросети не обучаются."));
      } else {
         String targetTier = args.length >= 2 ? args[1] : "all";
         CheckType filterType = null;
         if (args.length >= 3 && !args[2].equalsIgnoreCase("all")) {
            filterType = CheckType.fromString(args[2]);
         }

         boolean stopped = this.plugin.getModelManager().stopTraining(targetTier, filterType);
         if (stopped) {
            String targetDesc = filterType != null ? targetTier + " [" + filterType.getDisplayName() + "]" : targetTier;
            sender.sendMessage(
               Component.text(
                  "§8[§1D§9eap§bAC§8] §6Сигнал остановки отправлен для: §e" + targetDesc + "§6. Остановка происходит немедленно (на текущем батче)..."
               )
            );
         } else {
            sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §cНе найдено активных процессов обучения по указанным параметрам!"));
         }
      }
   }

   private void handleModel(CommandSender sender, String[] args) {
      if (args.length < 2) {
         sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §fТекущие активные модели: §b" + this.plugin.getCloudManager().getActiveModelsString()));
         sender.sendMessage(Component.text("§7Сменить (только одна модель): §e/dac model Mini §7| §e/dac model Pro"));
         sender.sendMessage(Component.text("§7Цены: §aMini §7— 1 токен/AIM, §bPro §7— §c4 §7токена/AIM и §c5 §7токенов/Pro-Attack"));
         sender.sendMessage(Component.text("§7Кулдаун между сменами: §e15 сек."));
      } else {
         StringBuilder sb = new StringBuilder();

         for (int i = 1; i < args.length; i++) {
            if (i > 1) {
               sb.append(" ");
            }

            sb.append(args[i]);
         }

         String input = sb.toString();
         String low = input.toLowerCase();
         boolean wantsMini = low.contains("mini");
         boolean wantsPro = low.contains("pro") || low.contains("mas");
         boolean wantsAll = low.contains("both") || low.contains("dual") || low.contains("all");
         if (wantsAll || (wantsMini && wantsPro) || (!wantsMini && !wantsPro)) {
            sender.sendMessage(Component.text(PREFIX + "§cМожно включить только одну модель: §e/dac model Mini §cили §e/dac model Pro§c."));
            return;
         }

         this.plugin.getCloudManager().requestModelChangeAsync(input, result -> {
            if (result.success()) {

               if (this.plugin.getModelManager() != null) {
                  this.plugin.getModelManager().setActiveModel(result.activeModels());
                  if (this.plugin.getHologramManager() != null) {
                     this.plugin.getHologramManager().refreshModelTags(this.plugin.getModelManager().getActiveModelName());
                  }
               }
               sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §a" + result.message() + " Активные: §b" + result.activeModels()));
               if (result.activeModels() != null && result.activeModels().toLowerCase().contains("pro")) {
                  notifyProCost(Bukkit.getConsoleSender());
                  for (Player admin : Bukkit.getOnlinePlayers()) {
                     if (admin.hasPermission("deapac.admin")) notifyProCost(admin);
                  }
               }
            } else {
               sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §c" + result.message()));
            }
         });
      }
   }

   public static void notifyProCost(CommandSender sender) {
      sender.sendMessage(Component.text(PREFIX + "§e§lВНИМАНИЕ: §fмодель §bPro §fвключена."
              + " §7Тарификация: §c4 токена §7за AIM-проверку и §c5 токенов §7за Pro-Attack."));
   }

   private void handleAddves(CommandSender sender, String[] args) {
      if (args.length < 4) {
         sender.sendMessage(Component.text(PREFIX + "§cИспользование: /dac addves <Mini|Pro> <Mini|Pro> <Aim|Attack|Block|all>"));
         sender.sendMessage(Component.text("§7Пример: §e/dac addves Mini Pro Aim §7— копирует датасет Mini-Aim в Pro-Aim"));
         return;
      }

      Boolean fromPro = parseTier(args[1]);
      Boolean toPro = parseTier(args[2]);
      if (fromPro == null || toPro == null) {
         sender.sendMessage(Component.text(PREFIX + "§cМодель должна быть §eMini §cили §ePro§c."));
         return;
      }
      if (fromPro.equals(toPro)) {
         sender.sendMessage(Component.text(PREFIX + "§cНечего копировать: модели совпадают."));
         return;
      }

      CheckType filterType = args[3].equalsIgnoreCase("all") ? null : CheckType.fromString(args[3]);
      if (filterType == null && !args[3].equalsIgnoreCase("all")) {
         sender.sendMessage(Component.text(PREFIX + "§cНеизвестная категория: §e" + args[3]));
         return;
      }

      try {
         ru.mevir.nyashac.data.DataManager.CopyResult res =
                 this.plugin.getDataManager().copyDataset(fromPro, toPro, filterType);
         sender.sendMessage(Component.text(String.format(
                 "%s§aДатасет скопирован §e%s → §b%s§a: §f%d §aCSV, §f%d §aокон в §f%d §aфайлах, пропущено §f%d§a.",
                 PREFIX, res.from(), res.to(), res.csvFiles(), res.windows(), res.seqFiles(), res.skipped())));
         if (res.windows() == 0 && res.csvFiles() == 0) {
            sender.sendMessage(Component.text("§7В выбранной категории нечего копировать — сначала запишите окна: §e/dac start ..."));
         } else {
            sender.sendMessage(Component.text("§7Обучить: §e/dac learn " + res.to() + " "
                    + (filterType == null ? "all" : filterType.getDisplayName().toLowerCase())));
         }
      } catch (Exception e) {
         sender.sendMessage(Component.text(PREFIX + "§cОшибка копирования: " + e.getMessage()));
      }
   }

   private static Boolean parseTier(String raw) {
      if (raw == null) return null;
      String s = raw.trim().toLowerCase();
      if (s.equals("mini")) return Boolean.FALSE;
      if (s.equals("pro") || s.equals("mas")) return Boolean.TRUE;
      return null;
   }

   private void handleCloud(CommandSender sender, String[] args) {
      CloudManager cm = this.plugin.getCloudManager();
      if (args.length < 2 || !args[1].equalsIgnoreCase("sync") && !args[1].equalsIgnoreCase("test")) {
         this.sendCloudInfo(sender);
      } else {
         sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §fПринудительный опрос облачного сервера..."));
         Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
            cm.syncHeartbeat();
            sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §aОпрос облачного сервера завершен!"));
            this.sendCloudInfo(sender);
         });
      }
   }

   private void sendCloudInfo(CommandSender sender) {
      CloudManager cm = this.plugin.getCloudManager();
      sender.sendMessage(Component.text("§8======== [§1D§9eap§bAC Cloud AI§8] ========"));
      sender.sendMessage(
         Component.text(
            "§fСтатус облака: " + (cm.isEnabled() ? (cm.isCloudActive() ? "§aВКЛЮЧЕНО (Активно)" : "§eВКЛЮЧЕНО (Локальный резерв)") : "§cВЫКЛЮЧЕНО")
         )
      );
      sender.sendMessage(Component.text("§fТариф (Subscription): §b" + cm.getSubscription() + " §7(лимит: §e" + cm.getHourlyQuota() + " §7запросов/час)"));
      sender.sendMessage(
         Component.text(String.format("§fОстаток запросов на этот час: §e%s §7/ §f%d", cm.getRemainingRequestsFormatted(), cm.getHourlyQuota()))
      );
      sender.sendMessage(Component.text(String.format("§fРейт-лимит: §e%.1f сек/запрос §7(батчинг всех игроков)", cm.getRateLimitMs() / 1000.0)));
      sender.sendMessage(Component.text("§fRender API: §7" + cm.getApiUrl() + " §8[" + cm.getLastCloudStatus() + "§8]"));
      sender.sendMessage(Component.text("§fПривязка IP: " + (cm.isIpValid() ? "§a✓ Валидно §7(IP: " + cm.getBoundServerIp() + ")" : "§c✗ Ошибка привязки IP")));
      sender.sendMessage(
         Component.text(
            String.format(
               "§fСтатистика: §a%d §fзапросов в облако, §e%d §fокон обработано (§7локально: %d§f)",
               cm.getTotalCloudRequests(),
               cm.getTotalCloudWindows(),
               cm.getTotalFallbackWindows()
            )
         )
      );
      sender.sendMessage(Component.text("§8=========================================================="));
   }

   private void handleMonitor(CommandSender sender, String[] args) {
      if (sender instanceof Player staff) {
         if (args.length >= 2 && !args[1].equalsIgnoreCase("all")) {
            Player target = Bukkit.getPlayer(args[1]);
            if (target == null) {
               sender.sendMessage(Component.text("§cИгрок §e" + args[1] + " §cне найден!"));
            } else {
               boolean enabled = this.plugin.getAimTracker().toggleMonitor(staff.getUniqueId(), target.getUniqueId());
               if (enabled) {
                  staff.sendMessage(
                     Component.text(
                        "§8[§1D§9eap§bAC§8] §aВключен персональный мониторинг игрока §e" + target.getName() + "§a! Проверки будут выводиться в чат."
                     )
                  );
               } else {
                  staff.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §eМониторинг игрока §f" + target.getName() + " §eотключен."));
               }
            }
         } else {
            boolean enabled = this.plugin.getAimTracker().toggleGlobalMonitor(staff.getUniqueId());
            if (enabled) {
               staff.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §aВключен мониторинг §eвсех игроков§a! Все проверки будут выводиться в чат."));
            } else {
               staff.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §eМониторинг всех игроков §cотключен§e."));
            }
         }
      } else {
         sender.sendMessage(Component.text("§cТолько игрок-администратор может использовать мониторинг!"));
      }
   }

   private void handleDelete(CommandSender sender, String[] args) {
      if (args.length < 2) {
         sender.sendMessage(Component.text("§cИспользование: §e/dac delete <ИмяФайла | Игрок | all>"));
         sender.sendMessage(Component.text("§7Файлов в базе: §e" + this.plugin.getDataManager().getFileCount()));
      } else {
         String target = args[1];
         int deleted = this.plugin.getDataManager().deleteTargetData(target);
         if (deleted > 0) {
            sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §aУспешно удалено файлов датасета: §e" + deleted));
         } else {
            sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §cФайлы по запросу \"§e" + target + "§c\" не найдены!"));
         }
      }
   }

   private void handleFake(CommandSender sender, String[] args) {
      if (!(sender instanceof Player player)) {
         sender.sendMessage(Component.text("§cТолько игрок может спавнить манекен!"));
      } else {
         boolean canMove = false;
         double speed = 0.22;
         if (args.length >= 2) {
            String arg1 = args[1].toLowerCase();
            if (arg1.equals("move") || arg1.equals("strafe") || arg1.equals("walk") || arg1.equals("run")) {
               canMove = true;
               if (args.length >= 3) {
                  try {
                     speed = Double.parseDouble(args[2].replace(",", "."));
                  } catch (NumberFormatException var10) {
                  }
               }
            } else if (!arg1.equals("still") && !arg1.equals("stop") && !arg1.equals("stay")) {
               try {
                  speed = Double.parseDouble(arg1.replace(",", "."));
                  canMove = true;
               } catch (NumberFormatException var9) {
               }
            } else {
               canMove = false;
            }
         }

         Entity npc = this.plugin.getFakePlayerManager().spawnFake(player, canMove, speed);
         if (canMove) {
            player.sendMessage(
               Component.text(
                  String.format(
                     "%s§aСоздан боевой NPC-манекен! §7[Режим: §eПередвижение §7(скорость: §b%.2f§7), Толкание: §cВыкл§7, Отдача: §bНезерит§7]",
                     "§8[§1D§9eap§bAC§8] ",
                     speed
                  )
               )
            );
         } else {
            player.sendMessage(
               Component.text("§8[§1D§9eap§bAC§8] §aСоздан тренировочный NPC-манекен! §7[Режим: §eНеподвижный§7, Толкание: §cВыкл§7, Отдача: §bНезерит§7]")
            );
            player.sendMessage(Component.text("§7(Для спавна с движением в разные стороны: §e/dac fake move [скорость]§7)"));
         }
      }
   }

   private void handleClearFakes(CommandSender sender) {
      int count = this.plugin.getFakePlayerManager().getCount();
      this.plugin.getFakePlayerManager().removeAll();
      sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §fУдалено манекенов: §e" + count));
   }

   private void setConfigValueSafely(String keyLeaf, String rawValue) {
      try {
         File configFile = new File(this.plugin.getDataFolder(), "config.yml");
         if (configFile.exists()) {
            List<String> lines = Files.readAllLines(configFile.toPath(), StandardCharsets.UTF_8);
            boolean replaced = false;

            for (int i = 0; i < lines.size(); i++) {
               String line = lines.get(i);
               String trimmed = line.trim();
               if (trimmed.startsWith(keyLeaf + ":")) {
                  int colonIdx = line.indexOf(58);
                  String prefix = line.substring(0, colonIdx + 1);
                  lines.set(i, prefix + " " + rawValue);
                  replaced = true;
                  break;
               }
            }

            if (replaced) {
               Files.write(configFile.toPath(), lines, StandardCharsets.UTF_8);
            }
         }
      } catch (Exception var11) {
         this.plugin.getLogger().warning("Could not safely update " + keyLeaf + " in config.yml: " + var11.getMessage());
      }
   }

   private void handleOffset(CommandSender sender, String[] args) {
      if (args.length < 2) {
         double current = this.plugin.getConfig().getDouble("hologram.y-offset", 0.7);
         sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §fТекущее смещение высоты голограммы: §e" + current + " §fблоков."));
         sender.sendMessage(Component.text("§7Изменить высоту: §e/dac offset <число> §7(например: 0.7, 1.2, 1.85)"));
      } else {
         try {
            double val = Double.parseDouble(args[1].replace(",", "."));
            this.plugin.getConfig().set("hologram.y-offset", val);
            this.setConfigValueSafely("y-offset", String.valueOf(val));
            this.plugin.getHologramManager().setGlobalOffset(val);
            sender.sendMessage(
               Component.text("§8[§1D§9eap§bAC§8] §aВысота голограммы над игроком установлена на §e" + val + " §aблоков! (Сохранено в config.yml)")
            );
         } catch (NumberFormatException var5) {
            sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §cНеверное число! Пример: §e/dac offset 0.7"));
         }
      }
   }

   private void handleReload(CommandSender sender) {
      ConfigUpdater.update(this.plugin);
      this.plugin.reloadConfig();
      this.plugin.getCloudManager().reloadConfig();
      this.plugin.getModelManager().loadModels();
      sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §aКонфигурация, наказания и модели перезагружены!"));
   }

   private void handleToken(CommandSender sender, String[] args) {
      if (args.length < 2) {
         String current = this.plugin.getConfig().getString("cloud.api-key", "");
         sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §fТекущий API токен: §e" + current));
         sender.sendMessage(Component.text("§7Установить и перезагрузить токен: §e/dac token <ТОКЕН>"));
      } else {
         String newToken = args[1].trim();
         this.plugin.getConfig().set("cloud.api-key", newToken);
         this.plugin.getConfig().set("license-key", newToken);
         this.plugin.saveConfig();
         this.plugin.getCloudManager().reloadConfig();
         sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §aAPI токен успешно сохранен и применен!"));
         sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §7Проверяем подключение к серверу..."));
         this.plugin.getCloudManager().syncHeartbeat();
      }
   }

   private void handleStatus(CommandSender sender) {
      CloudManager cm = this.plugin.getCloudManager();
      sender.sendMessage(Component.text("§8======== [§1D§9eap§bAC AI Status§8] ========"));
      sender.sendMessage(
         Component.text(
            "§fАктивная модель: §b"
               + this.plugin.getModelManager().getActiveModelName()
               + (this.plugin.getModelManager().isModelLoaded() ? " §a(Готова)" : " §c(Не обучена, /dac learn)")
         )
      );
      sender.sendMessage(Component.text("§fПорог чата: §c" + this.plugin.getConfig().getInt("notifications.alert-threshold", 70) + "%"));
      sender.sendMessage(
         Component.text("§fГолограммы над головами: §e" + (this.plugin.getConfig().getBoolean("hologram.enabled", true) ? "Включены" : "Выключены"))
      );
      sender.sendMessage(Component.text("§fСмещение высоты: §e" + this.plugin.getConfig().getDouble("hologram.y-offset", 1.85) + " блоков"));
      sender.sendMessage(Component.text("§fФайлов в датасете: §e" + this.plugin.getDataManager().getFileCount()));
      sender.sendMessage(Component.text("§fВсего сэмплов окон: §e" + this.plugin.getDataManager().getTotalSamples()));
      sender.sendMessage(Component.text("§fАктивных записей: §e" + this.plugin.getAimTracker().getActiveRecordings().size()));
      sender.sendMessage(Component.text("§fМанекенов на сервере: §e" + this.plugin.getFakePlayerManager().getCount()));
      sender.sendMessage(Component.text("§fРежим отладки: §e" + (this.plugin.isDebugMode() ? "§aВключен" : "§cВыключен")));
      sender.sendMessage(Component.text("§8=========================================="));
   }

   private void handleLearnState(CommandSender sender) {
      String activeModel = this.plugin.getModelManager().getActiveModelName();
      boolean loaded = this.plugin.getModelManager().isModelLoaded();
      DatasetSummary stats = this.plugin.getDataManager().getDatasetSummary();
      sender.sendMessage(Component.text("§8======== [§1D§9eap§bAC Learn State§8] ========"));
      sender.sendMessage(
         Component.text("§fАктивный уровень (Tier): §b" + activeModel + (loaded ? " §a(Готов к проверке)" : " §c(Нет обученных моделей, /dac learn)"))
      );
      sender.sendMessage(Component.text("§fСтатус моделей нейросети по категориям:"));
      Function<BaseNeuralModel, String> formatModel = m -> m != null && m.isTrained()
         ? String.format("§a✓ Обучена §7(Loss: §e%.4f§7, Acc: §a%.1f%%§7)", m.getLastLoss(), m.getLastAcc())
         : "§c✗ Не обучена";

      for (CheckType ct : CheckType.values()) {
         BaseNeuralModel miniM = this.plugin.getModelManager().getModel(false, ct);
         BaseNeuralModel proM = this.plugin.getModelManager().getModel(true, ct);
         sender.sendMessage(Component.text(String.format(" §8• §9[%d] %s:", ct.getId(), ct.getDisplayName().toUpperCase())));
         sender.sendMessage(Component.text("     §7Mini: " + formatModel.apply(miniM)));
         sender.sendMessage(Component.text("     §7Pro:  " + formatModel.apply(proM)));
      }

      sender.sendMessage(Component.text("§fСтатистика датасетов в папке data:"));
      sender.sendMessage(
         Component.text(
            String.format(
               " §8• §9[1] AIM (Прицеливание / KillAura)§7: всего §e%d §7сэмплов [Legit: §a%d§7, Cheat: §c%d§7]",
               stats.getTotalAim(),
               stats.aimLegitSamples,
               stats.aimCheatSamples
            )
         )
      );
      sender.sendMessage(
         Component.text(
            String.format(
               " §8• §9[2] ATTACK (Удары / TriggerBot)§7: всего §e%d §7сэмплов [Legit: §a%d§7, Cheat: §c%d§7]",
               stats.getTotalAttack(),
               stats.attackLegitSamples,
               stats.attackCheatSamples
            )
         )
      );
      sender.sendMessage(
         Component.text(
            String.format(
               " §8• §9[3] BLOCK (Scaffold / Crystal)§7: всего §e%d §7сэмплов [Legit: §a%d§7, Cheat: §c%d§7]",
               stats.getTotalBlock(),
               stats.blockLegitSamples,
               stats.blockCheatSamples
            )
         )
      );
      sender.sendMessage(Component.text(String.format("§fВсего файлов CSV: §b%d §7| Всего сэмплов окон: §a%d", stats.totalFiles, stats.getTotalSamples())));
      sender.sendMessage(Component.text("§fОкон с последовательностями тиков: §e" + this.plugin.getDataManager().getSequenceSampleCount()));
      sender.sendMessage(Component.text("§8================================================"));
   }

   private void handleDataGen(CommandSender sender, String[] args, String label) {
      double multiplier = 2.0;
      boolean includeSynth = true;
      String nameFilter = null;

      for (int i = 1; i < args.length; i++) {
         String a = args[i];
         if (!a.equalsIgnoreCase("orig") && !a.equalsIgnoreCase("only")) {
            try {
               multiplier = Double.parseDouble(a.replace(",", "."));
            } catch (NumberFormatException var17) {
               nameFilter = a;
            }
         } else {
            includeSynth = false;
         }
      }

      if (!(multiplier <= 0.0) && !(multiplier > 20.0)) {
         double finalMult = multiplier;
         boolean useSynth = includeSynth;
         String finalFilter = nameFilter;
         int before = this.plugin.getDataManager().getSequenceSampleCount();
         int copies = (int)Math.floor(multiplier);
         if (copies < 1) {
            copies = 1;
         }

         double frac = multiplier - Math.floor(multiplier);
         frac = Math.round(frac * 1000.0) / 1000.0;
         int pct = frac > 1.0E-4 ? (int)Math.round(frac * 100.0) : 100;
         sender.sendMessage(
            Component.text(
               String.format(
                  "%s§fГенерирую синтетику: §e%d §fвариант(ов) на запись (выборка: §a%d%% §fфайлов)...%s",
                  "§8[§1D§9eap§bAC§8] ",
                  copies,
                  pct,
                  finalFilter != null ? " §7[фильтр: §e" + finalFilter + "§7]" : ""
               )
            )
         );
         if (useSynth) {
            sender.sendMessage(
               Component.text(
                  "§7Повторный запуск множит базу. Когда синтетики станет много — добавляйте §eorig§7: §e/"
                     + label
                     + " datgen "
                     + (finalMult == (long)finalMult ? String.format("%d", (long)finalMult) : String.format(Locale.US, "%.1f", finalMult))
                     + " orig"
               )
            );
         }

         Bukkit.getScheduler()
            .runTaskAsynchronously(
               this.plugin,
               () -> {
                  try {
                     Stats stats = DatasetSynthesizer.generate(this.plugin.getDataManager().getSeqDir(), finalMult, useSynth, finalFilter);
                     int after = this.plugin.getDataManager().getSequenceSampleCount();
                     Bukkit.getScheduler()
                        .runTask(
                           this.plugin,
                           () -> {
                              sender.sendMessage(
                                 Component.text(
                                    String.format(
                                       "%s§aГотово! Записей обработано: §e%d§7, новых файлов: §e%d§7, окон: §e%d §f→ §a%d",
                                       "§8[§1D§9eap§bAC§8] ",
                                       stats.filesIn(),
                                       stats.filesOut(),
                                       stats.windowsIn(),
                                       stats.windowsOut()
                                    )
                                 )
                              );
                              sender.sendMessage(Component.text("§7Всего окон в базе: §e" + after + " §7(было §e" + before + "§7)."));
                              if (stats.skippedNonAim() > 0) {
                                 sender.sendMessage(
                                    Component.text(
                                       "§7Пропущено записей не AIM: §e"
                                          + stats.skippedNonAim()
                                          + " §7(в них признаки по кликам/блокам, тиками их не аугментировать)."
                                    )
                                 );
                              }

                              if (stats.fromSynthetic() > 0) {
                                 sender.sendMessage(
                                    Component.text(
                                       "§6Среди исходников синтетики: §e"
                                          + stats.fromSynthetic()
                                          + " §6— это копии копий, качество падает. Дальше лучше §e/"
                                          + label
                                          + " datgen "
                                          + finalMult
                                          + " orig"
                                    )
                                 );
                              }

                              sender.sendMessage(Component.text("§7Обучить заново: §e/" + label + " learn"));
                           }
                        );
                  } catch (Exception var10x) {
                     Bukkit.getScheduler()
                        .runTask(this.plugin, () -> sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §cОшибка генерации: " + var10x.getMessage())));
                  }
               }
            );
      } else {
         sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §cМножитель должен быть от 0.01 до 20."));
      }
   }

   private void handleDebug(CommandSender sender, String[] args) {
      if (args.length < 2) {
         sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §fРежим отладки сейчас: §e" + (this.plugin.isDebugMode() ? "§aВключен" : "§cВыключен")));
         sender.sendMessage(Component.text("§7Использование: §e/dac debug <on|off|toggle>"));
      } else {
         String action = args[1].toLowerCase();
         boolean newState;
         switch (action) {
            case "on":
            case "true":
            case "enable":
            case "enabled":
               newState = true;
               break;
            case "off":
            case "false":
            case "disable":
            case "disabled":
               newState = false;
               break;
            case "toggle":
               newState = !this.plugin.isDebugMode();
               break;
            default:
               sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §cНеверный аргумент! Используйте: on, off или toggle"));
               return;
         }

         this.plugin.setDebugMode(newState);
         this.plugin.getConfig().set("debug.enabled", newState);
         this.plugin.saveConfig();
         sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §aРежим отладки " + (newState ? "§aвключен" : "§cвыключен") + "§a!"));
      }
   }

   private void handleTestVl(CommandSender sender, String[] args, String label) {
      if (args.length < 2) {
         sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §cИспользование: §e/" + label + " testvl <Игрок> [vl1|vl2|vl3|vl4]"));
      } else {
         String targetName = args[1];
         Player target = Bukkit.getPlayer(targetName);
         if (target != null && target.isOnline()) {
            String vlLevel = args.length >= 3 ? args[2] : "vl1";
            this.plugin.getPenaltyManager().triggerVlManually(target, vlLevel, sender);
         } else {
            sender.sendMessage(Component.text("§8[§1D§9eap§bAC§8] §cИгрок §e" + targetName + " §cне найден в сети!"));
         }
      }
   }

   private void handleDisablePun(CommandSender sender, String[] args, String label) {
      Player target;
      Boolean explicitState = null;
      if (args.length < 2) {
         if (!(sender instanceof Player)) {
            sender.sendMessage(Component.text(PREFIX + "§cИспользование: §e/" + label + " disablePun <Игрок> [true|false]"));
            return;
         }
         target = (Player)sender;
      } else {
         target = Bukkit.getPlayer(args[1]);
         if (target == null) {
            sender.sendMessage(Component.text(PREFIX + "§cИгрок §e" + args[1] + " §cне найден в сети!"));
            return;
         }

         if (args.length >= 3) {
            if (args[2].equalsIgnoreCase("true") || args[2].equalsIgnoreCase("on") || args[2].equalsIgnoreCase("1")) {
               explicitState = true;
            } else if (args[2].equalsIgnoreCase("false") || args[2].equalsIgnoreCase("off") || args[2].equalsIgnoreCase("0")) {
               explicitState = false;
            }
         }
      }

      boolean disabled;
      if (explicitState != null) {
         this.plugin.getPenaltyManager().setDisabled(target.getUniqueId(), explicitState);
         disabled = explicitState;
      } else {
         disabled = this.plugin.getPenaltyManager().toggleDisabled(target.getUniqueId());
      }

      if (disabled) {
         sender.sendMessage(Component.text(PREFIX + "§fДля игрока §e" + target.getName() + " §cОТКЛЮЧЕНЫ §fобнаружения и наказания §7(алерты в чате скрыты)."));
         if (sender != target) {
            target.sendMessage(Component.text(PREFIX + "§7Отображение обнаружений и получение наказаний для вас §cотключено§7."));
         }
      } else {
         sender.sendMessage(Component.text(PREFIX + "§fДля игрока §e" + target.getName() + " §aВКЛЮЧЕНЫ §fобнаружения и наказания §7(алерты в чате показываются)."));
         if (sender != target) {
            target.sendMessage(Component.text(PREFIX + "§7Отображение обнаружений и получение наказаний для вас §aвключено§7."));
         }
      }
   }

   private void sendHelp(CommandSender sender, String label) {
      sender.sendMessage(Component.text("§8======== [§1D§9eap§bAC — Machine Learning Anti-Cheat§8] ========"));
      sender.sendMessage(Component.text("§9/" + label + " start <Игрок> <Legit|Cheat> [Mini|Pro] [1/2/3] §7— начать запись"));
      sender.sendMessage(Component.text("  §b1 §7= Aim (прицеливание)"));
      sender.sendMessage(Component.text("  §b2 §7= Attack (TriggerBot / AutoClicker)"));
      sender.sendMessage(Component.text("  §b3 §7= Block / Crystal PvP"));
      sender.sendMessage(Component.text("§9/" + label + " stop <Игрок> §7— остановить запись и сохранить"));
      sender.sendMessage(Component.text("§9/" + label + " delete <Файл|Игрок|all> §7— удалить базу данных / файлы"));
      sender.sendMessage(Component.text("§9/" + label + " learn [Mini|Pro] [1|2|3|all] §7— обучить нейросеть"));
      sender.sendMessage(Component.text("§9/" + label + " stoplearn [all|Mini|Pro] [all|aim|attack|block] §7— остановить процесс обучения"));
      sender.sendMessage(Component.text("§9/" + label + " addves <Mini|Pro> <Mini|Pro> <Aim|Attack|Block|all> §7— скопировать датасет между моделями"));
      sender.sendMessage(Component.text("§9/" + label + " model <Mini|Pro|Both> §7— переключить активную модель (Pro: 4 токена/AIM, 5/Pro-Attack)"));
      sender.sendMessage(Component.text("§9/" + label + " cloud [sync|test] §7— статистика облачного AI"));
      sender.sendMessage(Component.text("§9/" + label + " monitor <Игрок> §7— включить/выключить живой мониторинг"));
      sender.sendMessage(Component.text("§9/" + label + " offset <число> §7— настроить высоту голограммы над головой"));
      sender.sendMessage(Component.text("§9/" + label + " fake [still|move] [скорость] §7— заспавнить NPC-манекен игрока"));
      sender.sendMessage(Component.text("§9/" + label + " clearfake §7— убрать всех манекенов"));
      sender.sendMessage(Component.text("§9/" + label + " reload §7— перезагрузить config.yml"));
      sender.sendMessage(Component.text("§9/" + label + " status §7— статус моделей и датасетов"));
      sender.sendMessage(Component.text("§9/" + label + " learnstate §7— детальная статистика датасетов (модели, сэмплы, типы)"));
      sender.sendMessage(Component.text("§9/" + label + " debug <on|off|toggle> §7— включить/выключить отладку с детальным разбором детекта"));
      sender.sendMessage(Component.text("§9/" + label + " testvl <Игрок> [vl1|vl2|vl3|vl4] §7— проверить выдачу VL и выполнение наказания"));
      sender.sendMessage(Component.text("§9/" + label + " disablePun <Игрок> [true|false] §7— скрыть/показать обнаружения и наказания"));
      sender.sendMessage(Component.text("§9/" + label + " datgen [множитель/1.1] [orig] §7— синтетические записи (напр. 1.1 = 10% файлов)"));
      sender.sendMessage(Component.text("§8=========================================================="));
   }

   @Nullable
   public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
      if (args.length == 1) {
         return this.filter(
            List.of(
               "start",
               "stop",
               "train",
               "delete",
               "learn",
               "stoplearn",
               "learnstate",
               "model",
               "addves",
               "cloud",
               "monitor",
               "offset",
               "fake",
               "clearfake",
               "reload",
               "status",
               "debug",
               "testvl",
               "disablepun",
               "datgen",
               "help"
            ),
            args[0]
         );
      } else {
         if (args.length == 2) {
            if (args[0].equalsIgnoreCase("monitor")) {
               List<String> names = new ArrayList<>();
               names.add("all");

               for (Player p : Bukkit.getOnlinePlayers()) {
                  names.add(p.getName());
               }

               return this.filter(names, args[1]);
            }

            if (args[0].equalsIgnoreCase("start") || args[0].equalsIgnoreCase("stop") || args[0].equalsIgnoreCase("testvl") || args[0].equalsIgnoreCase("disablepun")) {
               List<String> names = new ArrayList<>();

               for (Player p : Bukkit.getOnlinePlayers()) {
                  names.add(p.getName());
               }

               return this.filter(names, args[1]);
            }

            if (args[0].equalsIgnoreCase("model")) {
               return this.filter(List.of("Mini", "Pro"), args[1]);
            }

            if (args[0].equalsIgnoreCase("addves")) {
               return this.filter(List.of("Mini", "Pro"), args[1]);
            }

            if (args[0].equalsIgnoreCase("cloud")) {
               return this.filter(List.of("status", "sync", "test"), args[1]);
            }

            if (args[0].equalsIgnoreCase("learn") || args[0].equalsIgnoreCase("train")) {
               return this.filter(List.of("Mini", "Pro"), args[1]);
            }

            if (args[0].equalsIgnoreCase("stoplearn")) {
               return this.filter(List.of("all", "Mini", "Pro"), args[1]);
            }

            if (args[0].equalsIgnoreCase("delete") || args[0].equalsIgnoreCase("del")) {
               List<String> suggestions = new ArrayList<>(List.of("all"));
               suggestions.addAll(this.plugin.getDataManager().getDatasetFilenames());
               return this.filter(suggestions, args[1]);
            }

            if (args[0].equalsIgnoreCase("debug")) {
               return this.filter(List.of("on", "off", "toggle"), args[1]);
            }

            if (args[0].equalsIgnoreCase("fake")) {
               return this.filter(List.of("still", "move"), args[1]);
            }

            if (args[0].equalsIgnoreCase("datgen") || args[0].equalsIgnoreCase("synth")) {
               return this.filter(List.of("1", "1.1", "2", "3"), args[1]);
            }
         }

         if (args.length == 3) {
            if (args[0].equalsIgnoreCase("addves")) {
               return this.filter(List.of("Mini", "Pro"), args[2]);
            }

            if (args[0].equalsIgnoreCase("testvl")) {
               return this.filter(List.of("vl1", "vl2", "vl3", "vl4", "1", "2", "3", "4"), args[2]);
            }

            if (args[0].equalsIgnoreCase("disablepun")) {
               return this.filter(List.of("true", "false"), args[2]);
            }

            if (args[0].equalsIgnoreCase("fake") && args[1].equalsIgnoreCase("move")) {
               return this.filter(List.of("0.15", "0.22", "0.35"), args[2]);
            }

            if (args[0].equalsIgnoreCase("start")) {
               return this.filter(List.of("Legit", "Cheat"), args[2]);
            }

            if (args[0].equalsIgnoreCase("datgen") || args[0].equalsIgnoreCase("synth")) {
               return this.filter(List.of("orig"), args[2]);
            }

            if (args[0].equalsIgnoreCase("learn") || args[0].equalsIgnoreCase("train") || args[0].equalsIgnoreCase("stoplearn")) {
               return this.filter(List.of("all", "1", "2", "3", "Aim", "Attack", "Block"), args[2]);
            }
         }

         if (args.length == 4 && args[0].equalsIgnoreCase("addves")) {
            return this.filter(List.of("Aim", "Attack", "Block", "all"), args[3]);
         } else if (args.length == 4 && args[0].equalsIgnoreCase("start")) {
            return this.filter(List.of("Aim", "Attack", "Block", "Mini", "Pro"), args[3]);
         } else if (args.length == 5 && args[0].equalsIgnoreCase("start")) {
            return this.filter(List.of("privet", "test1", "Aim", "Attack", "Block"), args[4]);
         } else {
            return args.length != 4 || !args[0].equalsIgnoreCase("datgen") && !args[0].equalsIgnoreCase("synth")
               ? List.of()
               : this.filter(List.of("orig"), args[3]);
         }
      }
   }

   private List<String> filter(List<String> list, String prefix) {
      List<String> res = new ArrayList<>();

      for (String s : list) {
         if (s.toLowerCase().startsWith(prefix.toLowerCase())) {
            res.add(s);
         }
      }

      return res;
   }
}
