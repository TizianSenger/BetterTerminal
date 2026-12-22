package dev.gimbal.ui;

import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.util.List;

/**
 * Alles, was Gimbal an Windows, macOS oder Linux abgibt: Auswahlfenster fuer Dateien und Ordner und Programme
 * ausserhalb, etwa den Explorer oder den Browser. In der App fragt es das System. Tests setzen mit
 * {@link #replace} etwas ein, das sofort antwortet; sonst bliebe der Test an einem Fenster haengen, das er nicht
 * schliessen kann, und genau diese Knoepfe blieben ungeprueft.
 */
public final class Native {
    /** Was das System beantwortet. null = abgebrochen. */
    public interface Answers {
        File save(FileChooser chooser, Window owner);

        File open(FileChooser chooser, Window owner);

        List<File> openMany(FileChooser chooser, Window owner);

        File folder(DirectoryChooser chooser, Window owner);

        /** @param what fuer Tests lesbar, etwa die Adresse; system tut es wirklich */
        void outside(String what, Action system) throws Exception;
    }

    @FunctionalInterface
    public interface Action {
        void run() throws Exception;
    }

    private static final Answers SYSTEM = new Answers() {
        @Override
        public File save(FileChooser chooser, Window owner) {
            return chooser.showSaveDialog(owner);
        }

        @Override
        public File open(FileChooser chooser, Window owner) {
            return chooser.showOpenDialog(owner);
        }

        @Override
        public List<File> openMany(FileChooser chooser, Window owner) {
            return chooser.showOpenMultipleDialog(owner);
        }

        @Override
        public File folder(DirectoryChooser chooser, Window owner) {
            return chooser.showDialog(owner);
        }

        @Override
        public void outside(String what, Action system) throws Exception {
            system.run();
        }
    };

    private static volatile Answers answers = SYSTEM;

    private Native() {}

    /** Nur fuer Tests. @param replacement null = wieder das System */
    public static void replace(Answers replacement) {
        answers = replacement == null ? SYSTEM : replacement;
    }

    public static File save(FileChooser chooser, Window owner) {
        return answers.save(chooser, owner);
    }

    public static File open(FileChooser chooser, Window owner) {
        return answers.open(chooser, owner);
    }

    public static List<File> openMany(FileChooser chooser, Window owner) {
        return answers.openMany(chooser, owner);
    }

    public static File folder(DirectoryChooser chooser, Window owner) {
        return answers.folder(chooser, owner);
    }

    /** Startet etwas ausserhalb von Gimbal. */
    public static void outside(String what, Action system) throws Exception {
        answers.outside(what, system);
    }
}
