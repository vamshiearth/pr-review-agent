import { checkFile } from '../review/checks'
import { asNewFile } from '../review/patch'
import type { Draft } from '../review/types'

export const SAMPLES = [
  {
    name: 'A search',
    path: 'OrderService.java',
    code: `public List<Order> search(String customer) {
    String sql = "SELECT * FROM orders WHERE customer = '" + customer + "'";
    return jdbc.query(sql, this::toOrder);
}

public boolean isPaid(Order order) {
    return order.status == "PAID";
}`,
  },
  {
    name: 'Mail settings',
    path: 'mailer.ts',
    code: `export const mailer = createTransport({
  host: 'smtp.example.com',
  user: 'orders',
  password: 'winter-storm-2026',
  tls: { rejectUnauthorized: false },
})`,
  },
  {
    name: 'A nightly job',
    path: 'InvoiceJob.java',
    code: `for (Customer customer : customers) {
    try {
        double total = 0;
        for (Order order : orderRepository.findByCustomer(customer)) {
            total += order.amount();
        }
        invoices.send(customer, total);
    } catch (Exception e) { }
}`,
  },
  {
    name: 'A Python script',
    path: 'report.py',
    code: `def report(user_id):
    print(f"Report for {user_id}")
    rows = db.execute(f"SELECT * FROM sales WHERE user_id = {user_id}")
    for row in rows:
        customer = client.get(f"/customers/{row.customer_id}")
        send(customer, row)`,
  },
]

const files: [path: string, code: string][] = [
  ['src/main/java/shop/OrderService.java', SAMPLES[0].code],
  ['src/main/java/shop/InvoiceJob.java', 'for (Order order : orders) {\n    customers.add(customerRepository.findById(order.customerId()));\n}'],
  ['src/config/mailer.ts', "console.log('mailer ready')"],
  ['legacy/Report.java', 'double total = 0;'],
]
/** A review to try the house rules on. */
export const RULES_EXAMPLE: Draft[] = [
  ...files.flatMap(([path, code]) => checkFile({ path, patch: asNewFile(code) })),
  { filePath: 'src/main/java/shop/OrderService.java', line: null, severity: 'NIT', category: 'MISSING_TEST', message: '', suggestedFix: null },
]
