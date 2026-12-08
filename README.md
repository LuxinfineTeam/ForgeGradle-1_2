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

//Если 1.7.10 - forge, если 1.12.2 - net.minecraftforge.gradle.forge 
apply plugin: 'forge'
//apply plugin: 'net.minecraftforge.gradle.forge'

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
    
    // Если нужно включить Scala библиотеки (по умолчанию они исключаются)
    //excludeScalaLibs=false

    // Если нужно включить twitch библиотеку (по умолчанию она исключается)
    //excludeTwitchLib=false
}
```

### Требования
- Gradle 6.7 (С этой версии введен toolchain api)
- JDK 8 (для запуска игры в IDE) и JDK 17-21 для запуска gradle

### Mixin для 1.7.10 и 1.12.2
```groovy
apply plugin: 'org.spongepowered.mixin'

mixin {
    add sourceSets.main, 'mixins.<my_mod>.refmap.json'
}
```

В зависимостях мода оставьте совместимые с ним Sponge Mixin и его
annotation processor. В конфиге миксинов укажите то же имя refmap.
Для запуска из Gradle (`runClient`) передайте MixinTweaker в аргументах
LaunchWrapper, не в аргументах JVM.

**Forge 1.12.2:** добавьте в существующий блок `minecraft`:

```groovy
minecraft {
    clientRunArgs = ['--tweakClass', 'org.spongepowered.asm.launch.MixinTweaker']
}
```

Если `clientRunArgs` уже задан, допишите эти два аргумента в список.
Для `runServer` используйте `serverRunArgs` с той же парой аргументов.

**Forge 1.7.10:** добавьте после применения плагина `forge`, вне блока `minecraft`:

```groovy
tasks.named('runClient', JavaExec) {
    args '--tweakClass', 'org.spongepowered.asm.launch.MixinTweaker'
}
```

Для `runServer` добавьте такой же блок с именем задачи `runServer`.
