# ForgeGradle by LuxinfineTeam
Это форк проекта https://github.com/anatawa12/ForgeGradle-1.2/

### Список изменений:
- Удалены все тестовые модули и зависимости (JUnit)
- Удален плагин launch4j и связанный с ним код
- Удалена интеграция с Eclipse IDE (плагин и workspace константы), сохранены только Eclipse JDT библиотеки для обработки кода
- Удалена поддержка LiteLoader плагина
- Удалена поддержка CurseForge плагина (загрузка модов на CurseForge)
- Удалена функция добавления git hash в версию манифеста
- Удалена задача проверки совместимости зависимостей с Java 8
- Удалены неиспользуемые зависимости (wagon-ssh, trove4j, httpclient/httpmime)
- Удалена интеграция с Crowdin API (задача загрузки локализаций)
- Удалены dev-задачи для разработки Forge (tasks/dev/, DevConstants)
- Удалена интеграция с Jenkins CI (JenkinsExtension)
- Подключен Dependabot для автоматического обновления зависимостей
- Поддержка запуска gradle на JDK 17-21
- Сохранение module (новое поле в IntelliJ IDEA конфигурациях) при запуске genIntellijRuns
- Использование org.glavo:pack200:0.3.0 для замены удаленного Pack200 класса из новых версий Java
- Компиляция класса GradleStart на java8 (изначально под java6 собиралось)
- Перенос таска genIntellijRuns в группу "ForgeGradle" (изначаньно таск валялся в other)
- Автоматический поиск Java8 через gradle toolchain api для запуска майнкрафт через runClient / runServer
- Добавлены проперти clientJvmArgs и serverJvmArgs в minecraft конфигурации, позволяющие настроить JVM аргументы запуска. Можно использовать для настроек по типу -Dfml.coreMods.load
- Добавлен параметр excludeScalaLibs (по умолчанию true) для исключения Scala и Akka библиотек из зависимостей Minecraft
- Небольшие оптимизации общей работы плагина за счет перехода на java nio в некоторых местах
- Поддержка автоматического применения _at.cfg из всех зависимостей проекта при setupDecompWorkspace. По умолчанию отключена, для активации указать useAtFromDependencies=true в minecraft конфигурации
- Поддержка современной версии Gradle - 9.7.0
- Обновление specialsource до последней версии для поддержки сборки модов выше java8
- Добавлен параметр excludeTwitchLib (по умолчанию true) для исключения твич библиотеки из Minecraft
- setupDecompWorkspace теперь публикует mcforge артефакт в maven-local с хешированием используемых AT, версии игры, версии forge и канала маппингов (В ориг версии артефакт генерировался в build/dirtyArtefacts в каждом проекте). Это означает, что сгенерированные сорцы mcforge теперь разделяемые меж проектов и меньше занимают места при большом кол-ве проектов на ПК
- Добавлен таск resetGeneratedWorkspaceCache для принудительного сброса mcforge артефакта (после него нужно вызвать setupDecompWorkspace для перегенерации)
- Оптимизация decompile таска: По умолчанию он очень долгий, в среднем выполняется около минуты. Оказалось, ForgeGradle валидирует .java классы игры после применения патчей путем попытки компиляции через javac команду. Это очень дорого. Заменено на ручную проверку парности скобок в коде, что дает тот же эффект валидации патчей, но в разы быстрее
- Декомпилированный майнкрафтфордж артефакт теперь кешируется в mavenLocal, что позволяет выполнять setupDecompWorkspace новых проектов без полной декомпиляции игры (процесс долгий, тк fernflower однопоточный)
- Поддержка 1.7.10 и 1.12.2 одним плагином
- Встроенная поддержка Sponge Mixins (Отдельно ставить MixinGradle не нужно)
- Поддержка clientRunArgs и serverRunArgs в minecraft блоке для 1.7.10
- Удаление распаковки мусора в build/tmp проектов при сетапе воркспейса 1.12.2. Побочный мусор от таска extractNatives
- Удаление мусора в build/tmp после сетапа воркспейса 1.7.10
- Возможность использовать sun.misc.Unsafe класс в коде без подкладывания класса в компилпаз вручную

### Пример подключения плагина:
```groovy
buildscript {
    repositories {
        maven { url 'https://jitpack.io' }
        maven {
            name 'forge'
            url 'https://maven.minecraftforge.net'
        }
    }
    dependencies {
        classpath('com.github.LuxinfineTeam.ForgeGradle-1_2:ForgeGradle:main-SNAPSHOT') {
            changing = true
        }
    }
}

// Движок выбирается по полной версии из minecraft.version.
apply plugin: 'team.luxinfine.forge'
// Прежние явные ID также работают: forge (1.7.10), net.minecraftforge.gradle.forge (1.12.2).

[compileJava, compileTestJava]*.options*.encoding = 'UTF-8'
compileJava { options.release = 8 }

version = "1.0"
base {
    archivesName = "MyModName"
}

minecraft {
    //Поддерживаются 1.7.10 и 1.12.2 версии
    version = "1.7.10-10.13.4.1614-1.7.10"
    //version = "1.12.2-14.23.5.2847"
    replace '@VERSION@', version

    // Опциональный *-dev.jar для libs другого мода: только .class с MCP-именами
    //makeDevJar = true
    
    // Можно задать аргументы запуска, опционально
    clientJvmArgs = [
        '-Xmx2048M',
        '-Xms1024M',
    ]
    serverJvmArgs = [
        '-Xmx2048M',
        '-Xms1024M',
    ]
    
    //Если нужно включить AT из модов - раскомментируйте эту строку
    //useAtFromDependencies=true
    
    // На 1.7.10 и 1.12.2 Scala/Akka исключены по умолчанию.
    //excludeScalaLibs = false // Вернуть Scala/Akka, если они нужны моду

    // Только 1.7.10: Twitch исключён по умолчанию. В 1.12.2 этой зависимости нет.
    //excludeTwitchLib=false
}
```

### Mixins
Этот плагин предоставляет встроенный плагин для Sponge Mixins. Ставить отдельный MixinGradle не требуется
```groovy
apply plugin: 'org.spongepowered.mixin'

repositories {
    mavenCentral()
    maven { url 'https://repo.spongepowered.org/repository/maven-public/' }
}

dependencies {
    implementation 'org.spongepowered:mixin:0.8.7'
    annotationProcessor 'org.spongepowered:mixin:0.8.7:processor'
}

mixin {
    add sourceSets.main, 'mixins.my_mod.refmap.json'
}

minecraft {
    clientRunArgs = ['--tweakClass', 'org.spongepowered.asm.launch.MixinTweaker']
    // Раскомментируйте, если нужны миксины при runServer:
    // serverRunArgs = ['--tweakClass', 'org.spongepowered.asm.launch.MixinTweaker']
}

jar {
    manifest.attributes(
        'TweakClass': 'org.spongepowered.asm.launch.MixinTweaker',
        'MixinConfigs': 'mixins.my_mod.json'
    )
}
```
В `src/main/resources/mixins.my_mod.json` укажите
`"refmap": "mixins.my_mod.refmap.json"` и перечислите свои классы миксинов.
ForgeGradle подключает сборочную интеграцию, но не встраивает Sponge Mixin в
готовый JAR мода: при запуске вне Gradle рантайм Mixin должен быть установлен
в сборке.

### Требования
- Gradle 6.7 (С этой версии введен toolchain api)
- JDK 8 (для запуска игры в IDE) и JDK 17-21 для запуска gradle

### Общий кеш Minecraft

ForgeGradle 1.7.10 и 1.12.2 координируют доступ к кешу в одном Gradle User
Home. Пока одна сборка работает с ним, другая ждёт освобождения блокировки.
Независимые Gradle User Home можно использовать одновременно. Команда
cleanCache тоже берёт эту блокировку. Старые версии ForgeGradle, которые не
знают о блокировке, лучше не запускать одновременно с новой на одном кеше.

### NVIDIA (Windows, только Minecraft 1.7.10)

`gradlew.bat runClientNvidia` запускает обычный ForgeGradle dev-клиент через
LWJGL 2, встроенный в окно Java AWT. Используйте при падении обычного
`runClient` в драйвере OpenGL. Задача использует Java 8, `minecraft.runDir`,
`clientRunArgs` и `clientJvmArgs`; классы и ресурсы лежат рядом в
`build/runClientNvidia/game`. Обычные задачи и JAR мода не меняются.
В IntelliJ IDEA задачу можно выбрать в Gradle → Tasks → ForgeGradle.
