/** A rule of the household's records was not met. The message is written for the person using the app. */
export class BusinessRuleError extends Error {
    constructor(message) {
        super(message);
        this.name = 'BusinessRuleError';
    }
}

/**
 * The text to show for any error. Rule errors and the database's own guard messages (the triggers say things like
 * "Work records cannot be changed") are shown as they are; anything else gets a plain explanation.
 */
export function messageFor(error) {
    if (error instanceof BusinessRuleError) {
        return error.message;
    }
    const text = error && error.message ? String(error.message) : String(error);
    if (/constraint failed|SQLITE_|no such|syntax error/i.test(text)) {
        return 'That could not be saved because it does not fit the records already kept (' + text + '). Nothing was changed.';
    }
    return text;
}
