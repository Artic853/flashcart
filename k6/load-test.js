import http from 'k6/http';
import { check, sleep } from 'k6';

// Mixed workload through the API gateway: ~90% catalog browsing, ~10% checkout.
export const options = {
    stages: [
        { duration: '2m', target: 100 },   // Ramp up
        { duration: '5m', target: 1000 },  // Sustained load
        { duration: '2m', target: 0 },     // Ramp down
    ],
    thresholds: {
        http_req_failed: ['rate<0.05'],
        http_req_duration: ['p(99)<500'],
    },
};

const BASE = __ENV.BASE_URL || 'http://localhost:8080';

export default function () {
    if (Math.random() < 0.9) {
        browse();
    } else {
        checkout();
    }
    sleep(Math.random());
}

function browse() {
    const list = http.get(`${BASE}/products?page=0&size=20`);
    check(list, { 'list 200': (r) => r.status === 200 });

    const id = Math.floor(Math.random() * 5) + 1;
    const detail = http.get(`${BASE}/products/${id}`);
    check(detail, { 'detail 200': (r) => r.status === 200 });
}

function checkout() {
    const payload = JSON.stringify({
        userId: Math.floor(Math.random() * 1000) + 1,
        items: [{ productId: Math.floor(Math.random() * 5) + 1, quantity: 1 }],
    });
    const res = http.post(`${BASE}/orders`, payload, {
        headers: { 'Content-Type': 'application/json' },
    });
    // 409 = out of stock, which is a correct business outcome under load
    check(res, { 'order 200/409': (r) => r.status === 200 || r.status === 409 });
}
