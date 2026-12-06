Work in the repository in the current directory. Read README.md first: it says how to build and run the program.

- The program starts at `app.Main` (`src/main/java/app/Main.java`), and `./build.sh` compiles everything under `src/main/java` into `build/app.jar`. Keep it that way. Run `./build.sh` and test the jar it produces: that jar is what gets checked.
- The shell is zsh on macOS. BSD `sed` needs `sed -i ''`. A variable holding a command with arguments is not split into words: use a function, not `L="java -jar build/app.jar"; $L ...`. Stay in the repository directory, and put temporary files in a directory made with `mktemp -d`.
- Other jobs run on this machine at the same time. Never use `pkill`, `killall` or `kill` on a process name or pattern: it kills other people's work. Stop only a process you started, by its PID.

The ticket follows.

