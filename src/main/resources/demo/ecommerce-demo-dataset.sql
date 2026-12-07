-- ReqPilot AI demo dataset: synthetic e-commerce project (ECOMMERCE).
-- NOT a Flyway migration and never loaded in production: see DemoDatasetLoader and docs/demo-dataset.md.
--
-- Idempotent and deterministic: removes the ECOMMERCE project and re-inserts identical content,
-- addressed by business keys only (database ids may differ between loads).
--
-- Intentional information gaps: loyalty earning rate, redemption conversion rate, point expiry,
-- refund/cancellation effects on points, crediting time and similar rules are NOT defined here.
-- Do not add such rules without an explicit business decision (see docs/demo-dataset.md).

DELETE FROM acceptance_criteria
WHERE user_story_id IN (SELECT s.id
                        FROM user_stories s
                                 JOIN projects p ON p.id = s.project_id
                        WHERE p.project_key = 'ECOMMERCE');

DELETE FROM user_stories
WHERE project_id IN (SELECT id FROM projects WHERE project_key = 'ECOMMERCE');

DELETE FROM feature_areas
WHERE project_id IN (SELECT id FROM projects WHERE project_key = 'ECOMMERCE');

DELETE FROM projects
WHERE project_key = 'ECOMMERCE';

INSERT INTO projects (project_key, name, description)
VALUES ('ECOMMERCE', 'Demo e-commerce platform',
        'Synthetic online shop used to demonstrate ReqPilot AI. Customers browse products, check out as registered customers or guests, pay online and can join a loyalty programme.');

INSERT INTO feature_areas (project_id, code, name, description)
SELECT p.id, v.code, v.name, v.description
FROM projects p
         CROSS JOIN (VALUES ('CHECKOUT', 'Checkout',
                             'Cart review, discount codes, guest checkout and order confirmation.'),
                            ('PAYMENT', 'Payment',
                             'Online payment methods, payment authorisation and refunds.'),
                            ('LOYALTY', 'Loyalty programme',
                             'Loyalty membership and loyalty points. Most programme rules are not defined yet.'))
    AS v(code, name, description)
WHERE p.project_key = 'ECOMMERCE';

INSERT INTO user_stories (project_id, feature_area_id, story_key, title, description, status)
SELECT p.id, fa.id, v.story_key, v.title, v.description, v.status
FROM (VALUES
          -- CHECKOUT
          ('CHECKOUT', 'US-CHK-01', 'Review cart before placing an order',
           'As a customer, I want to review the items, quantities, prices and the order total before placing an order, so that I know exactly what I will pay.',
           'CONFIRMED'),
          ('CHECKOUT', 'US-CHK-02', 'Apply a discount code at checkout',
           'As a customer, I want to enter a discount code at checkout, so that I get the price reduction offered by a marketing campaign. Only one discount code can be applied per order.',
           'CONFIRMED'),
          ('CHECKOUT', 'US-CHK-03', 'Check out as a guest',
           'As a visitor without an account, I want to place an order as a guest by providing an email address, so that I can buy without registering.',
           'CONFIRMED'),
          ('CHECKOUT', 'US-CHK-04', 'Receive an order confirmation',
           'As a customer, I want to receive an order confirmation email after placing an order, so that I have a record of my purchase.',
           'CONFIRMED'),
          -- PAYMENT
          ('PAYMENT', 'US-PAY-01', 'Pay by card',
           'As a customer, I want to pay for my order with a credit or debit card, so that I can complete the purchase online. Card data is handled only by the external payment service provider.',
           'CONFIRMED'),
          ('PAYMENT', 'US-PAY-02', 'Pay with a digital wallet',
           'As a customer, I want to pay with a supported digital wallet, so that I can pay without entering card details.',
           'CONFIRMED'),
          ('PAYMENT', 'US-PAY-03', 'Refund a cancelled order',
           'As a customer service agent, I want to refund the full amount of a cancelled order to the original payment method, so that the customer gets their money back.',
           'CONFIRMED'),
          ('PAYMENT', 'US-PAY-04', 'Partially refund returned items',
           'As a customer service agent, I want to refund only the returned items of an order, so that customers who return part of an order are reimbursed correctly.',
           'CONFIRMED'),
          -- LOYALTY
          ('LOYALTY', 'US-LOY-01', 'Join the loyalty programme',
           'As a registered customer, I want to join the loyalty programme from my account settings, so that I can take part in loyalty benefits. Membership is free of charge. Guests cannot join without creating an account.',
           'CONFIRMED'),
          ('LOYALTY', 'US-LOY-02', 'View loyalty points balance',
           'As a loyalty member, I want to see my current points balance in my account, so that I know how many points I have.',
           'CONFIRMED'),
          ('LOYALTY', 'US-LOY-03', 'Collect points for purchases',
           'As a loyalty member, I want to collect points when I buy products, so that I am rewarded for my purchases. Open question recorded by the product owner: the earning rate has not been decided yet.',
           'DRAFT'),
          ('LOYALTY', 'US-LOY-04', 'Exchange points for a discount',
           'As a loyalty member, I want to exchange my points for a discount on an order, so that I benefit from the points I collected. Open question recorded by the product owner: how points convert into a discount is still to be defined with the finance team.',
           'DRAFT'))
         AS v(area_code, story_key, title, description, status)
         JOIN projects p ON p.project_key = 'ECOMMERCE'
         JOIN feature_areas fa ON fa.project_id = p.id AND fa.code = v.area_code;

INSERT INTO acceptance_criteria (user_story_id, position, description)
SELECT s.id, v.position, v.description
FROM (VALUES
          -- CHECKOUT (6)
          ('US-CHK-01', 1,
           'Given a cart with items, when the customer opens the checkout summary, then each item is shown with its quantity, unit price and line total.'),
          ('US-CHK-01', 2,
           'Given the checkout summary, when the order total is displayed, then it equals the sum of the line totals plus shipping costs minus applied discounts.'),
          ('US-CHK-02', 1,
           'Given a valid and active discount code, when the customer applies it, then the discount is shown as a separate line in the checkout summary and the order total is reduced accordingly.'),
          ('US-CHK-02', 2,
           'Given an expired or unknown discount code, when the customer applies it, then the code is rejected with an error message and the order total is unchanged.'),
          ('US-CHK-03', 1,
           'Given a visitor who is not signed in, when they choose guest checkout and provide a valid email address and delivery address, then they can place the order without creating an account.'),
          ('US-CHK-04', 1,
           'Given an order whose payment has been authorised, when the order is confirmed, then an email with the order number, the ordered items and the order total is sent to the customer.'),
          -- PAYMENT (6)
          ('US-PAY-01', 1,
           'Given a valid card, when the payment service provider authorises the payment, then the order status changes to PAID.'),
          ('US-PAY-01', 2,
           'Given a declined card, when the payment service provider rejects the authorisation, then the order remains unpaid and the customer can retry with another payment method.'),
          ('US-PAY-02', 1,
           'Given the customer selects a supported digital wallet, when the wallet payment is confirmed, then the order status changes to PAID.'),
          ('US-PAY-03', 1,
           'Given a paid order that is cancelled before shipment, when the agent issues a refund, then the full amount paid is returned to the original payment method.'),
          ('US-PAY-03', 2,
           'Given a refund has been issued, when the payment service provider confirms the refund, then the order status changes to REFUNDED and the customer is notified by email.'),
          ('US-PAY-04', 1,
           'Given a paid order of which some items are returned, when the agent issues a partial refund, then only the amount for the returned items is refunded and the order status changes to PARTIALLY_REFUNDED.'),
          -- LOYALTY (6)
          ('US-LOY-01', 1,
           'Given a signed-in registered customer who is not a member, when they join the loyalty programme and accept the programme terms, then they become a loyalty member.'),
          ('US-LOY-01', 2,
           'Given a visitor who checks out as a guest, when the order is placed, then no loyalty membership is created.'),
          ('US-LOY-02', 1,
           'Given a signed-in loyalty member, when they open the loyalty section of their account, then their current points balance is displayed.'),
          ('US-LOY-02', 2,
           'Given a new loyalty member who has not collected any points yet, when they open the loyalty section, then a balance of zero points is displayed.'),
          ('US-LOY-03', 1,
           'Given a loyalty member who placed an order, when points for that order are credited, then the points balance increases and the credit is listed in the loyalty section.'),
          ('US-LOY-04', 1,
           'Given a loyalty member who uses points for a discount at checkout, when the checkout summary is displayed, then the points discount is shown as a separate line, distinct from discount codes.'))
         AS v(story_key, position, description)
         JOIN projects p ON p.project_key = 'ECOMMERCE'
         JOIN user_stories s ON s.project_id = p.id AND s.story_key = v.story_key;
