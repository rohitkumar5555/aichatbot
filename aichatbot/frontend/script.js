const API_BASE = "";
let currentUser = null;
let conversationHistory = [];

function switchTab(tab) {
    const loginForm = document.getElementById("loginForm");
    const registerForm = document.getElementById("registerForm");
    const loginTab = document.getElementById("loginTab");
    const registerTab = document.getElementById("registerTab");
    clearStatus();

    if (tab === "login") {
        loginForm.classList.remove("hidden");
        registerForm.classList.add("hidden");
        loginTab.classList.add("active");
        registerTab.classList.remove("active");
        return;
    }

    registerForm.classList.remove("hidden");
    loginForm.classList.add("hidden");
    registerTab.classList.add("active");
    loginTab.classList.remove("active");
}

async function registerUser() {
    const payload = {
        name: document.getElementById("registerName").value.trim(),
        email: document.getElementById("registerEmail").value.trim(),
        password: document.getElementById("registerPassword").value.trim()
    };

    const response = await fetch(`${API_BASE}/register`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload)
    });

    const data = await response.json();
    showStatus(data.message, data.success);

    if (data.success) {
        switchTab("login");
        document.getElementById("loginEmail").value = payload.email;
        document.getElementById("loginPassword").value = "";
    }
}

async function login() {
    const payload = {
        email: document.getElementById("loginEmail").value.trim(),
        password: document.getElementById("loginPassword").value.trim()
    };

    const response = await fetch(`${API_BASE}/login`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload)
    });

    const data = await response.json();

    if (!data.success) {
        showStatus(data.message || "Login failed", false);
        return;
    }

    currentUser = {
        email: payload.email,
        name: data.name || payload.email.split("@")[0]
    };

    document.getElementById("authPanel").classList.add("hidden");
    document.getElementById("chatPanel").classList.remove("hidden");
    document.getElementById("welcomeName").textContent = currentUser.name;
    document.getElementById("welcomeText").textContent = currentUser.email;
    document.getElementById("supportPanel").classList.add("hidden");
    conversationHistory = [];
    renderHistory();
    resetConversation();
    clearStatus();
}

async function sendMsg() {
    const input = document.getElementById("msg");
    const message = input.value.trim();
    const aiMode = document.getElementById("aiToggle").checked;

    if (!message) {
        return;
    }

    appendMessage("user", message, "You");
    input.value = "";
    autoGrow(input);

    const response = await fetch(`${API_BASE}/chat`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
            email: currentUser ? currentUser.email : "",
            message,
            mode: aiMode ? "ai" : "predefined"
        })
    });

    const data = await response.json();
    appendMessage("bot", data.reply || "No response received.", "Assistant");
}

function appendMessage(role, text, metaLabel) {
    const messages = document.getElementById("messages");
    const wrapper = document.createElement("div");
    wrapper.className = `message ${role}`;

    const avatar = document.createElement("div");
    avatar.className = "avatar";
    avatar.textContent = role === "user" ? "You" : "AI";

    const content = document.createElement("div");
    content.className = "message-content";

    const bubble = document.createElement("div");
    bubble.className = "bubble";
    bubble.textContent = text;

    const meta = document.createElement("span");
    meta.className = "meta";
    meta.textContent = `${metaLabel} - ${new Date().toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })}`;

    content.appendChild(bubble);
    content.appendChild(meta);

    if (role === "user") {
        wrapper.appendChild(content);
        wrapper.appendChild(avatar);
    } else {
        wrapper.appendChild(avatar);
        wrapper.appendChild(content);
    }

    messages.appendChild(wrapper);
    messages.scrollTop = messages.scrollHeight;
}

function resetConversation() {
    saveCurrentConversation();
    document.getElementById("messages").innerHTML = `
        <div class="message bot">
            <div class="avatar">AI</div>
            <div class="message-content">
                <div class="bubble">
                    Hello! Main NovaChat hoon. Aap mujhse is project ka architecture, Java backend, MySQL integration, login system, ya AI mode ke baare me pooch sakte hain.
                </div>
                <span class="meta">Assistant</span>
            </div>
        </div>
    `;
    document.getElementById("msg").value = "";
    autoGrow(document.getElementById("msg"));
}

function logout() {
    currentUser = null;
    conversationHistory = [];
    document.getElementById("chatPanel").classList.add("hidden");
    document.getElementById("authPanel").classList.remove("hidden");
    document.getElementById("supportPanel").classList.add("hidden");
    renderHistory();
    resetConversation();
}

function fillSuggestion(text) {
    const input = document.getElementById("msg");
    input.value = text;
    autoGrow(input);
    input.focus();
}

function showStatus(message, success = false) {
    const status = document.getElementById("statusMessage");
    status.textContent = message;
    status.className = success ? "status-message success" : "status-message error";
}

function clearStatus() {
    const status = document.getElementById("statusMessage");
    status.textContent = "";
    status.className = "status-message";
}

function handleKey(event) {
    if (event.key === "Enter" && !event.shiftKey) {
        event.preventDefault();
        sendMsg();
    }
}

function autoGrow(element) {
    element.style.height = "auto";
    element.style.height = `${Math.min(element.scrollHeight, 200)}px`;
}

function saveCurrentConversation() {
    const messages = Array.from(document.querySelectorAll("#messages .bubble")).map((bubble) => bubble.textContent.trim());
    if (messages.length <= 1) {
        return;
    }

    const firstUserBubble = document.querySelector("#messages .message.user .bubble");
    const title = firstUserBubble ? firstUserBubble.textContent.trim().slice(0, 32) : "New conversation";

    conversationHistory.unshift({
        title: title || "New conversation",
        time: new Date().toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" }),
        messagesHtml: document.getElementById("messages").innerHTML
    });

    conversationHistory = conversationHistory.slice(0, 8);
    renderHistory();
}

function renderHistory() {
    const historyList = document.getElementById("historyList");
    if (!historyList) {
        return;
    }

    if (conversationHistory.length === 0) {
        historyList.innerHTML = `<p class="history-empty">No saved chats yet</p>`;
        return;
    }

    historyList.innerHTML = conversationHistory.map((item, index) => `
        <button class="history-item" onclick="loadConversation(${index})">
            <strong>${escapeHtml(item.title)}</strong>
            <span>${item.time}</span>
        </button>
    `).join("");
}

function loadConversation(index) {
    const item = conversationHistory[index];
    if (!item) {
        return;
    }
    document.getElementById("messages").innerHTML = item.messagesHtml;
}

function toggleSupportPanel() {
    document.getElementById("supportPanel").classList.toggle("hidden");
}

function escapeHtml(text) {
    return text
        .replace(/&/g, "&amp;")
        .replace(/</g, "&lt;")
        .replace(/>/g, "&gt;")
        .replace(/"/g, "&quot;")
        .replace(/'/g, "&#039;");
}

document.getElementById("aiToggle").addEventListener("change", (event) => {
    const enabled = event.target.checked;
    document.getElementById("modeBadge").textContent = enabled ? "AI Mode" : "Predefined Mode";
});

document.getElementById("msg").addEventListener("input", (event) => {
    autoGrow(event.target);
});

renderHistory();
