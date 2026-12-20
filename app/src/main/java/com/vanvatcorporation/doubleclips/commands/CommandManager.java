package com.vanvatcorporation.doubleclips.commands;

import com.vanvatcorporation.doubleclips.commands.base.CommandUtils;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Stack;

public class CommandManager {
    private final int MAX_HISTORY = 100;
    private Deque<CommandUtils.Command> undoStack = new ArrayDeque<>();
    private Deque<CommandUtils.Command> redoStack = new ArrayDeque<>();
    private StateChangeListener stateChangeListener = null;
    private CommandActionListener commandActionListener = null;

    /**
     * Interface for listening to undo/redo state changes.
     * Used to update UI button states.
     */
    public interface StateChangeListener {
        void onStateChanged(boolean canUndo, boolean canRedo);
    }

    /**
     * Interface for listening to command actions (execute, undo, redo).
     * Used to display toast notifications.
     */
    public interface CommandActionListener {
        void onCommandExecuted(CommandUtils.Command command);
        void onCommandUndone(CommandUtils.Command command);
        void onCommandRedone(CommandUtils.Command command);
    }

    /**
     * While a project is edited live with others: what an undo step changed is taken back field by field (only mine), instead of
     * putting old objects back that others may have changed since. Null when there is nobody else.
     */
    public interface Journal {
        void done(CommandUtils.Command command);
        /** False when it does not know the step: the command then does it itself. */
        boolean undo(CommandUtils.Command command);
        boolean redo(CommandUtils.Command command);
    }
    private Journal journal = null;

    public void setJournal(Journal journal) { this.journal = journal; }
    public Journal getJournal() { return journal; }

    /**
     * Set listener for command actions
     */
    public void setCommandActionListener(CommandActionListener listener) {
        this.commandActionListener = listener;
    }

    /**
     * Set listener for state changes
     */
    public void setStateChangeListener(StateChangeListener listener) {
        this.stateChangeListener = listener;
    }

    /**
     * Execute a command and add it to the undo stack.
     * Clears the redo stack as new actions invalidate redo history.
     */
    public void executeCommand(CommandUtils.Command cmd) {
        cmd.execute();
        undoStack.push(cmd);
        redoStack.clear();
        if (journal != null) journal.done(cmd);

        if (undoStack.size() > MAX_HISTORY) {
            undoStack.removeLast(); // prune oldest
        }

        if (commandActionListener != null) {
            commandActionListener.onCommandExecuted(cmd);
        }
        notifyStateChanged();
    }

    
    public boolean isUndoAvailable() { return !undoStack.isEmpty(); }
    
    /**
     * Undo the last command
     */
    public void undo() {
        if (isUndoAvailable()) {
            CommandUtils.Command cmd = undoStack.pop();
            if (journal == null || !journal.undo(cmd)) cmd.undo();
            redoStack.push(cmd);
            if (commandActionListener != null) {
                commandActionListener.onCommandUndone(cmd);
            }
            notifyStateChanged();
        }
    }

    public boolean isRedoAvailable() { return !redoStack.isEmpty(); }
    
    /**
     * Redo the last undone command
     */
    public void redo() {
        if (isRedoAvailable()) {
            CommandUtils.Command cmd = redoStack.pop();
            if (journal == null || !journal.redo(cmd)) cmd.execute();
            undoStack.push(cmd);
            if (commandActionListener != null) {
                commandActionListener.onCommandRedone(cmd);
            }
            notifyStateChanged();
        }
    }

    /**
     * Clear all command history
     */
    public void clearHistory() {
        undoStack.clear();
        redoStack.clear();
        notifyStateChanged();
    }

    /**
     * Get the number of commands in undo stack
     */
    public int getUndoCount() {
        return undoStack.size();
    }

    /**
     * Get the number of commands in redo stack
     */
    public int getRedoCount() {
        return redoStack.size();
    }

    /**
     * Notify listener of state changes
     */
    private void notifyStateChanged() {
        if (stateChangeListener != null) {
            stateChangeListener.onStateChanged(isUndoAvailable(), isRedoAvailable());
        }
    }
}

