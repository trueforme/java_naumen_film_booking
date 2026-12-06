document.querySelectorAll("[data-auto-submit]").forEach(form => {
    form.addEventListener("change", () => form.requestSubmit());
});

document.querySelectorAll("[data-hall-editor]").forEach(editor => {
    const form = editor.closest("form");
    const rows = editor.querySelector("[data-hall-rows]");
    const details = editor.querySelector("[data-row-details]");
    const bulk = editor.querySelector("[data-hall-bulk]");
    const rowCount = editor.querySelector("[data-row-count]");
    const defaultSeats = editor.querySelector("[data-default-seats]");
    const totalLabel = editor.querySelector("[data-hall-total]");
    const template = rows.firstElementChild.cloneNode(true);
    let cachedRows = Array.from(rows.children);

    function rowInputs() {
        return Array.from(rows.querySelectorAll("input"));
    }

    function messageFor(input) {
        if (input.matches(":disabled")) {
            return "";
        }
        if (input.type === "number") {
            if (input.validity.badInput || input.validity.stepMismatch) {
                return "Введите целое число";
            }
            if (!input.value) {
                return "Заполните это поле";
            }
            if (input.valueAsNumber < Number(input.min)) {
                return `Введите число не меньше ${input.min}`;
            }
            if (input.valueAsNumber > Number(input.max)) {
                return `Введите число не больше ${input.max}`;
            }
        } else {
            if (input.required && !input.value.trim()) {
                return "Укажите название зала";
            }
            if (Array.from(input.value.trim()).length > Number(input.dataset.maxLength)) {
                return `Название зала не должно превышать ${input.dataset.maxLength} символов`;
            }
        }
        return "";
    }

    function validate(input) {
        const message = messageFor(input);
        const error = document.getElementById(input.getAttribute("aria-describedby"));
        error.textContent = message;
        input.classList.toggle("is-invalid", !!message);
        if (message) {
            input.setAttribute("aria-invalid", "true");
        } else {
            input.removeAttribute("aria-invalid");
        }
        return !message;
    }

    function updateTotal() {
        const total = rowInputs().reduce((sum, input) => sum + (input.validity.valid ? input.valueAsNumber : 0), 0);
        totalLabel.textContent = `Всего мест: ${total}`;
    }

    function renderRows(resetSeats) {
        if (messageFor(rowCount) || messageFor(defaultSeats)) {
            return;
        }
        if (resetSeats) {
            cachedRows = [];
        }
        while (cachedRows.length < rowCount.valueAsNumber) {
            const row = template.cloneNode(true);
            const input = row.querySelector("input");
            input.value = String(defaultSeats.valueAsNumber);
            input.classList.remove("is-invalid");
            input.removeAttribute("aria-invalid");
            row.querySelector("[data-field-error]").textContent = "";
            cachedRows.push(row);
        }
        rows.replaceChildren(...cachedRows.slice(0, rowCount.valueAsNumber));
        Array.from(rows.children).forEach((row, index) => {
            const input = row.querySelector("input");
            const label = row.querySelector("label");
            const error = row.querySelector("[data-field-error]");
            input.id = `row-seats-${index}`;
            input.name = `seatsPerRow[${index}]`;
            error.id = `${input.id}-error`;
            input.setAttribute("aria-describedby", error.id);
            label.htmlFor = input.id;
            label.textContent = `Ряд ${index + 1}`;
        });
        updateTotal();
    }

    form.addEventListener("input", event => {
        if (event.target.matches("[data-validate]")) {
            validate(event.target);
        }
    }, true);
    form.addEventListener("submit", event => {
        let firstInvalid;
        form.querySelectorAll("[data-validate]").forEach(input => {
            if (!validate(input)) {
                firstInvalid ??= input;
                if (rows.contains(input)) {
                    details.open = true;
                }
            }
        });
        if (firstInvalid) {
            event.preventDefault();
            firstInvalid.focus();
        } else {
            rowInputs().forEach(input => { input.value = String(input.valueAsNumber); });
        }
    });

    if (bulk) {
        const inputs = rowInputs();
        bulk.hidden = false;
        rowCount.value = cachedRows.length;
        if (inputs[0].value) {
            defaultSeats.value = inputs[0].value;
        }
        if (inputs.every(input => !input.value) && !form.querySelector(".is-invalid, [role=alert]")) {
            cachedRows = [];
        }
        rowCount.addEventListener("input", () => renderRows(false));
        defaultSeats.addEventListener("input", () => renderRows(true));
        renderRows(false);
    }

    rows.addEventListener("input", () => {
        const inputs = rowInputs();
        if (defaultSeats && inputs[0].value && inputs.every(input => input.value === inputs[0].value)) {
            defaultSeats.value = inputs[0].value;
            validate(defaultSeats);
        }
        updateTotal();
    });
    updateTotal();
});

document.querySelectorAll("[data-hall-scroll]").forEach(scroll => {
    scroll.scrollLeft = (scroll.scrollWidth - scroll.clientWidth) / 2;
});
