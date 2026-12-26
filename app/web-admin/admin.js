// Conductores Pro - Admin Dashboard Logic
const SECRET_KEY = "CONDUCTORES_PRO_KEYGEN_2026_SECRET";
const STORAGE_KEY = "conductores_pro_drivers_db_v1";

// Demo drivers if local storage is empty
const INITIAL_DEMO_DRIVERS = [
    {
        uuid: "d-1",
        name: "Carlos Gómez",
        phone: "5491160155606",
        driverId: "CP-4821-M7",
        city: "Buenos Aires (Uber y DiDi)",
        status: "ACTIVE",
        expiryDate: Date.now() + (22 * 24 * 60 * 60 * 1000),
        registeredAt: Date.now() - (8 * 24 * 60 * 60 * 1000)
    },
    {
        uuid: "d-2",
        name: "Martín Rodríguez",
        phone: "5491133445566",
        driverId: "CP-8319-K2",
        city: "Córdoba (Uber)",
        status: "TRIAL",
        expiryDate: Date.now() + (4 * 24 * 60 * 60 * 1000),
        registeredAt: Date.now() - (3 * 24 * 60 * 60 * 1000)
    },
    {
        uuid: "d-3",
        name: "Luciano Herrera",
        phone: "5491166778899",
        driverId: "CP-9012-P4",
        city: "Rosario (DiDi y aRemo)",
        status: "EXPIRED",
        expiryDate: Date.now() - (1 * 24 * 60 * 60 * 1000),
        registeredAt: Date.now() - (9 * 24 * 60 * 60 * 1000)
    }
];

let drivers = [];

// Initialize
document.addEventListener("DOMContentLoaded", () => {
    loadDrivers();
    renderDashboard();
    setupEventListeners();
});

function loadDrivers() {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (raw) {
        try {
            drivers = JSON.parse(raw);
        } catch (e) {
            drivers = INITIAL_DEMO_DRIVERS;
        }
    } else {
        drivers = INITIAL_DEMO_DRIVERS;
        saveDrivers();
    }
}

function saveDrivers() {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(drivers));
}

// Generate Activation Code (Exact SHA-256 matching Android app)
async function generateActivationCode(driverId, days) {
    const cleanId = driverId.trim().toUpperCase().replace(/[^A-Z0-9]/g, "");
    const prefix = days < 0 ? "CPVIP" : `CP${days}`;
    const payload = `${cleanId}-${prefix}-${SECRET_KEY}`;

    const msgBuffer = new TextEncoder().encode(payload);
    const hashBuffer = await crypto.subtle.digest("SHA-256", msgBuffer);
    const hashArray = Array.from(new Uint8Array(hashBuffer));
    const hashHex = hashArray.map(b => b.toString(16).padStart(2, '0')).join('');

    const shortHash = hashHex.substring(0, 6).toUpperCase();
    return `${prefix}-${shortHash}`;
}

// Render Dashboard
function renderDashboard() {
    updateKPIs();
    renderTable();
}

function updateKPIs() {
    const now = Date.now();
    let active = 0;
    let trial = 0;
    let expired = 0;

    drivers.forEach(d => {
        if (d.status === "VIP" || (d.expiryDate > now && d.status === "ACTIVE")) {
            active++;
        } else if (d.status === "TRIAL" && d.expiryDate > now) {
            trial++;
        } else {
            expired++;
        }
    });

    document.getElementById("kpi-total").innerText = drivers.length;
    document.getElementById("kpi-active").innerText = active;
    document.getElementById("kpi-trial").innerText = trial;
    document.getElementById("kpi-expired").innerText = expired;
    
    // Revenue estimation ($5.000 ARS per active subscriber)
    const revenue = active * 5000;
    document.getElementById("kpi-revenue").innerText = `$${revenue.toLocaleString("es-AR")}`;
}

function renderTable() {
    const tbody = document.getElementById("driver-tbody");
    tbody.innerHTML = "";

    const search = document.getElementById("search-input").value.toLowerCase();
    const filter = document.getElementById("filter-status").value;
    const now = Date.now();

    const filtered = drivers.filter(d => {
        const matchesSearch = d.name.toLowerCase().includes(search) || 
                              d.driverId.toLowerCase().includes(search) || 
                              d.phone.includes(search);
        
        const isAct = d.status === "VIP" || (d.expiryDate > now && d.status === "ACTIVE");
        const isTr = d.status === "TRIAL" && d.expiryDate > now;
        const isExp = !isAct && !isTr;

        if (filter === "ACTIVE") return matchesSearch && isAct;
        if (filter === "TRIAL") return matchesSearch && isTr;
        if (filter === "EXPIRED") return matchesSearch && isExp;
        return matchesSearch;
    });

    if (filtered.length === 0) {
        tbody.innerHTML = `<tr><td colspan="6" style="text-align: center; color: #64748B; padding: 30px;">No se encontraron conductores</td></tr>`;
        return;
    }

    filtered.forEach(d => {
        const isAct = d.status === "VIP" || (d.expiryDate > now && d.status === "ACTIVE");
        const isTr = d.status === "TRIAL" && d.expiryDate > now;

        let statusHtml = "";
        if (d.status === "VIP") {
            statusHtml = `<span class="status-pill status-active">👑 VIP PERMANENTE</span>`;
        } else if (isAct) {
            statusHtml = `<span class="status-pill status-active">🟢 ACTIVO</span>`;
        } else if (isTr) {
            const daysLeft = Math.ceil((d.expiryDate - now) / (1000 * 60 * 60 * 24));
            statusHtml = `<span class="status-pill status-trial">🎁 PRUEBA (${daysLeft}d)</span>`;
        } else {
            statusHtml = `<span class="status-pill status-expired">🔴 VENCIDO</span>`;
        }

        const dateStr = d.status === "VIP" ? "Ilimitado" : new Date(d.expiryDate).toLocaleDateString("es-AR");

        const tr = document.createElement("tr");
        tr.innerHTML = `
            <td>
                <div class="driver-info-name">${d.name}</div>
                <div class="driver-info-sub">${d.city || "Sin ciudad"}</div>
            </td>
            <td>
                <a href="https://wa.me/${d.phone}" target="_blank" style="color: #38BDF8; text-decoration: none;">
                    💬 +${d.phone}
                </a>
            </td>
            <td>
                <span class="driver-id-tag">${d.driverId}</span>
            </td>
            <td>${statusHtml}</td>
            <td>${dateStr}</td>
            <td>
                <div class="action-buttons">
                    <button class="btn btn-secondary btn-sm" onclick="quickGenCode('${d.driverId}', '${d.name}', '${d.phone}', 30)">🔑 Código 30d</button>
                    <button class="btn btn-primary btn-sm" onclick="extendDays('${d.uuid}', 30)">+30 Días</button>
                    <button class="btn btn-secondary btn-sm" onclick="deleteDriver('${d.uuid}')" style="color:#EF4444;">🗑️</button>
                </div>
            </td>
        `;
        tbody.appendChild(tr);
    });
}

// Quick action: Generate code and trigger WhatsApp
async function quickGenCode(driverId, name, phone, days) {
    const code = await generateActivationCode(driverId, days);
    const msg = `Hola ${name}! Confirmamos tu pago de suscripción para Conductores Pro.\n\n` +
                `🔑 Tu Código de Activación (${days} Días) es:\n👉 *${code}*\n\n` +
                `Pégalo en la app en "Ingresar Código de Activación" y toca Activar. ¡Muchas gracias por tu suscripción!`;

    const url = `https://wa.me/${phone}?text=${encodeURIComponent(msg)}`;
    window.open(url, "_blank");
}

// Quick action: Extend days
function extendDays(uuid, days) {
    const d = drivers.find(item => item.uuid === uuid);
    if (!d) return;

    const now = Date.now();
    const base = d.expiryDate > now ? d.expiryDate : now;
    d.expiryDate = base + (days * 24 * 60 * 60 * 1000);
    d.status = "ACTIVE";

    saveDrivers();
    renderDashboard();
    alert(`✔ Se agregaron ${days} días a ${d.name}. Nuevo vencimiento: ${new Date(d.expiryDate).toLocaleDateString("es-AR")}`);
}

function deleteDriver(uuid) {
    if (!confirm("¿Eliminar este conductor del sistema?")) return;
    drivers = drivers.filter(d => d.uuid !== uuid);
    saveDrivers();
    renderDashboard();
}

// Event Listeners
function setupEventListeners() {
    document.getElementById("search-input").addEventListener("input", renderTable);
    document.getElementById("filter-status").addEventListener("change", renderTable);

    // Register Modal
    const modal = document.getElementById("driver-modal");
    document.getElementById("btn-new-driver").addEventListener("click", () => {
        document.getElementById("driver-form").reset();
        modal.style.display = "flex";
    });
    document.getElementById("btn-close-modal").addEventListener("click", () => {
        modal.style.display = "none";
    });

    document.getElementById("driver-form").addEventListener("submit", (e) => {
        e.preventDefault();
        const name = document.getElementById("driver-name").value.trim();
        const phone = document.getElementById("driver-phone").value.replace(/[^0-9]/g, "");
        const driverId = document.getElementById("driver-id").value.trim().toUpperCase();
        const city = document.getElementById("driver-city").value.trim();
        const plan = document.getElementById("driver-plan").value;

        const now = Date.now();
        let status = "ACTIVE";
        let expiryDate = now + (30 * 24 * 60 * 60 * 1000);

        if (plan === "TRIAL") {
            status = "TRIAL";
            expiryDate = now + (7 * 24 * 60 * 60 * 1000);
        } else if (plan === "90") {
            expiryDate = now + (90 * 24 * 60 * 60 * 1000);
        } else if (plan === "365") {
            expiryDate = now + (365 * 24 * 60 * 60 * 1000);
        } else if (plan === "VIP") {
            status = "VIP";
            expiryDate = now + (3650 * 24 * 60 * 60 * 1000);
        }

        const newDriver = {
            uuid: `d-${Date.now()}`,
            name,
            phone,
            driverId,
            city,
            status,
            expiryDate,
            registeredAt: now
        };

        drivers.unshift(newDriver);
        saveDrivers();
        modal.style.display = "none";
        renderDashboard();
        alert(`✔ Conductor ${name} registrado con éxito.`);
    });

    // Keygen manual calculation
    document.getElementById("btn-calc-code").addEventListener("click", async () => {
        const id = document.getElementById("manual-driver-id").value.trim();
        const days = parseInt(document.getElementById("manual-plan-days").value, 10);
        if (!id) {
            alert("Ingresa un ID de conductor (ej: CP-8492-X1)");
            return;
        }

        const code = await generateActivationCode(id, days);
        document.getElementById("generated-code-display").innerText = code;
        document.getElementById("keygen-result").style.display = "flex";

        document.getElementById("btn-copy-code").onclick = () => {
            navigator.clipboard.writeText(code);
            alert(`Código ${code} copiado al portapapeles.`);
        };

        document.getElementById("btn-whatsapp-code").onclick = () => {
            const msg = `Hola! Tu código de activación de Conductores Pro para el ID *${id}* es:\n\n👉 *${code}*\n\nPégalo en la app para activar tu membresía. ¡Gracias!`;
            window.open(`https://wa.me/?text=${encodeURIComponent(msg)}`, "_blank");
        };
    });

    // Export JSON
    document.getElementById("btn-export").addEventListener("click", () => {
        const dataStr = "data:text/json;charset=utf-8," + encodeURIComponent(JSON.stringify(drivers, null, 2));
        const a = document.createElement('a');
        a.setAttribute("href", dataStr);
        a.setAttribute("download", `conductores_pro_backup_${new Date().toISOString().slice(0,10)}.json`);
        document.body.appendChild(a);
        a.click();
        a.remove();
    });

    // Import JSON
    const fileImport = document.getElementById("file-import");
    document.getElementById("btn-import").addEventListener("click", () => fileImport.click());
    fileImport.addEventListener("change", (e) => {
        const file = e.target.files[0];
        if (!file) return;
        const reader = new FileReader();
        reader.onload = (event) => {
            try {
                const imported = JSON.parse(event.target.result);
                if (Array.isArray(imported)) {
                    drivers = imported;
                    saveDrivers();
                    renderDashboard();
                    alert("✔ Base de datos importada correctamente.");
                }
            } catch (err) {
                alert("Error al leer el archivo JSON.");
            }
        };
        reader.readAsText(file);
    });
}
